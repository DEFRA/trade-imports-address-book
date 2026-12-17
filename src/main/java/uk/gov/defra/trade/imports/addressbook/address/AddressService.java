package uk.gov.defra.trade.imports.addressbook.address;

import io.micrometer.core.annotation.Timed;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import uk.gov.defra.trade.imports.addressbook.ListPaging;
import uk.gov.defra.trade.imports.addressbook.SearchTerms;
import uk.gov.defra.trade.imports.addressbook.configuration.AddressTtlConfig;
import uk.gov.defra.trade.imports.addressbook.exceptions.NotFoundException;
import uk.gov.defra.trade.imports.addressbook.logging.LogFields;
import uk.gov.defra.trade.imports.addressbook.logging.NamedValuesText;
import uk.gov.defra.trade.imports.addressbook.metrics.AddressMetrics;

/** Lists, creates, reads, updates and soft-deletes an organisation's addresses. */
@Service
@Slf4j
public class AddressService {

  /**
   * What a caller is told when an address is not theirs, as well as when it does not exist: a
   * cross-organisation request and an unknown id are deliberately indistinguishable, so the address
   * book never confirms that another organisation holds a given id.
   */
  public static final String ADDRESS_NOT_FOUND = "Address not found";

  public static final String ADDRESS_ID = "addressId";

  private final AddressRepository repository;
  private final AddressMapper addressMapper;
  private final AddressMetrics addressMetrics;
  private final AddressTtlConfig ttlConfig;

  public AddressService(
      AddressRepository repository,
      AddressMapper addressMapper,
      AddressMetrics addressMetrics,
      AddressTtlConfig ttlConfig) {
    this.repository = repository;
    this.addressMapper = addressMapper;
    this.addressMetrics = addressMetrics;
    this.ttlConfig = ttlConfig;
  }

  /**
   * One page of the organisation's live addresses, newest first.
   *
   * @param organisationId the owning organisation id, from the identity header
   * @param page the 1-based page number
   * @param requestedPageSize the page size from {@link ListPaging#MIN_PAGE_SIZE} to {@link
   *     ListPaging#MAX_PAGE_SIZE}, or null for {@link ListPaging#DEFAULT_PAGE_SIZE}
   * @param filters the request's filters, each optional
   * @return one page of live addresses with pagination metadata
   * @throws uk.gov.defra.trade.imports.addressbook.exceptions.BadRequestException if {@code page}
   *     is less than 1 or {@code requestedPageSize} is outside {@link ListPaging#MIN_PAGE_SIZE} to
   *     {@link ListPaging#MAX_PAGE_SIZE}
   */
  @Timed("service.list.time")
  public AddressPageResponse list(
      String organisationId, int page, Integer requestedPageSize, RequestedListFilters filters) {
    ListPaging.requirePositivePage(page);
    int pageSize = ListPaging.servedPageSize(requestedPageSize);

    Pageable pageable =
        PageRequest.of(
            page - 1,
            pageSize,
            Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));

    Page<Address> result =
        repository.listLiveAddresses(organisationId, criteriaOf(filters), pageable);
    List<AddressResponse> items =
        result.getContent().stream().map(addressMapper::toResponse).toList();
    return new AddressPageResponse(
        items, page, pageSize, (int) result.getTotalElements(), result.getTotalPages());
  }

  private static ListCriteria criteriaOf(RequestedListFilters requested) {
    return new ListCriteria(requested.roles(), matchesOf(requested));
  }

  private static List<ListCriteria.Match> matchesOf(RequestedListFilters requested) {
    List<ListCriteria.Match> matches = new ArrayList<>();
    if (!requested.searchTerm().isEmpty()) {
      matches.add(
          new ListCriteria.TextMatching(SearchTerms.toPartialMatchRegex(requested.searchTerm())));
    }
    if (!requested.countryCodes().isEmpty()) {
      matches.add(new ListCriteria.InCountries(requested.countryCodes()));
    }
    if (!requested.searchRoles().isEmpty()) {
      matches.add(new ListCriteria.HoldingAnyRole(requested.searchRoles()));
    }
    return matches;
  }

  /**
   * Saves a new {@code ACTIVE} address owned by {@code organisationId}. Outside prod, when a TTL is
   * configured, it is given an {@code expireAt} counted from now, which a later update or soft
   * delete leaves as is.
   *
   * @param request the validated create body (client-supplied fields only)
   * @param organisationId the owning organisation id
   * @return the saved address, with its assigned id and timestamps
   */
  @Timed("service.create.time")
  public Address create(AddressRequest request, String organisationId) {
    Address address = addressMapper.toEntity(request);
    address.setOrganisationId(organisationId);
    address.setStatus(AddressStatus.ACTIVE);
    stampExpiry(address);

    Address saved = repository.save(address);
    addressMetrics.countChange(AddressMetrics.Change.CREATE);
    LogFields.withTenantMessage(log.atInfo(), NamedValuesText.of(ADDRESS_ID, saved.getId()))
        .log("Created address");
    return saved;
  }

  private void stampExpiry(Address address) {
    Integer days = ttlConfig.days();
    if (days == null || ttlConfig.isProd()) {
      return;
    }
    address.setExpireAt(Instant.now().plus(days, ChronoUnit.DAYS));
  }

  /**
   * Fetches one address by id within the caller's organisation, soft-deleted addresses included.
   *
   * @param id the address id
   * @param organisationId the caller's organisation id
   * @return the address, with {@code status DELETED} if it was soft-deleted; empty if the id is
   *     unknown or belongs to another organisation
   */
  @Timed("service.get.time")
  public Optional<Address> get(String id, String organisationId) {
    return repository.findByIdAndOrganisationId(id, organisationId);
  }

  /**
   * Replaces every client-supplied field of a live address in the caller's organisation. Its {@code
   * id}, {@code organisationId}, {@code status} and {@code createdAt} are kept, and {@code
   * modifiedAt} is bumped.
   *
   * @param id the address id
   * @param request the validated update body (client-supplied fields only)
   * @param organisationId the caller's organisation id
   * @return the updated address
   * @throws NotFoundException if the id is unknown, belongs to another organisation, or is
   *     soft-deleted
   */
  @Timed("service.update.time")
  public Address update(String id, AddressRequest request, String organisationId) {
    Address existing =
        repository
            .findByIdAndOrganisationId(id, organisationId)
            .filter(address -> address.getStatus() != AddressStatus.DELETED)
            .orElseThrow(() -> NotFoundException.addressNotFound(id, organisationId));

    addressMapper.updateEntity(request, existing);

    Address saved = repository.save(existing);
    addressMetrics.countChange(AddressMetrics.Change.UPDATE);
    LogFields.withTenantMessage(log.atInfo(), NamedValuesText.of(ADDRESS_ID, saved.getId()))
        .log("Updated address");
    return saved;
  }

  /**
   * Sets an address in the caller's organisation to {@code status DELETED} and bumps its {@code
   * modifiedAt}; the address is kept. An address that is already {@code DELETED} is left unchanged.
   *
   * @param id the address id
   * @param organisationId the caller's organisation id
   * @throws NotFoundException if the id is unknown or belongs to another organisation
   */
  @Timed("service.delete.time")
  public void delete(String id, String organisationId) {
    Address existing =
        repository
            .findByIdAndOrganisationId(id, organisationId)
            .orElseThrow(() -> NotFoundException.addressNotFound(id, organisationId));

    if (existing.getStatus() == AddressStatus.DELETED) {
      LogFields.withTenantMessage(log.atInfo(), NamedValuesText.of(ADDRESS_ID, id))
          .log("Address already deleted, left unchanged");
      return;
    }

    existing.setStatus(AddressStatus.DELETED);
    repository.save(existing);
    addressMetrics.countChange(AddressMetrics.Change.DELETE);
    LogFields.withTenantMessage(log.atInfo(), NamedValuesText.of(ADDRESS_ID, existing.getId()))
        .log("Soft-deleted address");
  }
}
