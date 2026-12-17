package uk.gov.defra.trade.imports.addressbook.address;

import io.micrometer.core.annotation.Timed;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import uk.gov.defra.trade.imports.addressbook.ListPaging;
import uk.gov.defra.trade.imports.addressbook.OrganisationScope;
import uk.gov.defra.trade.imports.addressbook.exceptions.NotFoundException;
import uk.gov.defra.trade.imports.addressbook.exceptions.Problem;
import uk.gov.defra.trade.imports.addressbook.exceptions.ValidationProblem;
import uk.gov.defra.trade.imports.addressbook.filter.IdentityHeaderFilter;
import uk.gov.defra.trade.imports.addressbook.logging.LogFields;
import uk.gov.defra.trade.imports.addressbook.logging.NamedValuesText;

/**
 * REST API for an organisation's address book. Every operation is path-scoped to an
 * {@code orgId} and authorised against the caller's trusted {@code Trade-Imports-Organisation-Id}
 * forwarded header: the path is never trusted alone. A caller whose organisation disagrees with
 * the path {@code orgId} gets a 404, so another organisation's addresses are never disclosed.
 */
@RestController
@RequestMapping("/organisation/{orgId}/addresses")
@Tag(name = "addresses", description = "Address book, scoped to the caller's organisation")
@SecurityRequirement(name = "Trade-Imports-Organisation-Id")
@Slf4j
@RequiredArgsConstructor
public class AddressController {

  private static final String RESOURCE_TYPE = "address";

  private final AddressService addressService;
  private final AddressMapper addressMapper;

  /**
   * Lists the caller's live addresses, newest first, one page at a time. {@code page} is 1-based
   * (default 1) and {@code pageSize} runs from {@link ListPaging#MIN_PAGE_SIZE} to {@link
   * ListPaging#MAX_PAGE_SIZE} (default {@link ListPaging#DEFAULT_PAGE_SIZE}); an
   * out-of-range or non-numeric value for either is a 400 bad-request problem with no {@code errors} map. The
   * response is a top-level object ({@code items} + pagination metadata), never a bare array.
   *
   * @param orgId the organisation scope from the path, authorised against the identity header
   * @param organisationId the caller's organisation id, from {@code Trade-Imports-Organisation-Id}
   * @param page the 1-based page number (default 1)
   * @param pageSize the number of addresses a page, or null for the default
   * @param q the optional search term, as its {@code @Parameter} describes
   * @param countryCodes the optional country codes, as their {@code @Parameter} describes
   * @param roles the optional roles to keep, as their {@code @Parameter} describes
   * @param searchRoles the optional search roles, as their {@code @Parameter} describes
   * @return 200 with one page of live addresses
   */
  @GetMapping
  @Operation(
      operationId = "list-addresses",
      summary = "List the caller's live addresses (paginated, searchable)")
  @ApiResponse(
      responseCode = "200",
      description = "One page of the caller's live addresses",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON_VALUE,
              schema = @Schema(implementation = AddressPageResponse.class)))
  @ApiResponse(
      responseCode = "400",
      description =
          "An out-of-range or non-numeric page or page size, an unknown role or search role,"
              + " or a missing org header",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = Problem.class)))
  @ApiResponse(
      responseCode = "404",
      description = "Path orgId does not match the caller's organisation header",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = Problem.class)))
  @ApiResponse(
      responseCode = "500",
      description = "Unexpected server error",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = Problem.class)))
  @Timed("controller.list.time")
  public AddressPageResponse list(
      @PathVariable String orgId,
      @RequestHeader(IdentityHeaderFilter.ORGANISATION_ID_HEADER) String organisationId,
      @Parameter(
              description = "1-based page number",
              schema = @Schema(type = "integer", format = "int32", minimum = "1", defaultValue = "1"))
          @RequestParam(defaultValue = "1")
          int page,
      @Parameter(
              description =
                  "Addresses a page, from "
                      + ListPaging.MIN_PAGE_SIZE
                      + " to "
                      + ListPaging.MAX_PAGE_SIZE
                      + " (default "
                      + ListPaging.DEFAULT_PAGE_SIZE
                      + ")",
              schema =
                  @Schema(
                      type = "integer",
                      format = "int32",
                      minimum = "" + ListPaging.MIN_PAGE_SIZE,
                      maximum = "" + ListPaging.MAX_PAGE_SIZE,
                      defaultValue = "" + ListPaging.DEFAULT_PAGE_SIZE))
          @RequestParam(required = false)
          Integer pageSize,
      @Parameter(
              description =
                  "Case-insensitive partial-word search over name, address line 1, address line"
                      + " 2, town or city, county and postcode. An address matching q, a"
                      + " countryCode or a searchRole is returned.")
          @RequestParam(required = false)
          String q,
      @Parameter(
              description =
                  "ISO alpha-2 country codes. Repeatable. An address in any of them matches the"
                      + " search, as one matching q or a searchRole does.")
          @RequestParam(name = "countryCode", required = false)
          List<String> countryCodes,
      @Parameter(
              description =
                  "Keeps only addresses holding any of these roles. Repeatable. Narrows the"
                      + " search (q, countryCode and searchRole); an address with no roles never"
                      + " matches. An unknown value is refused with 400.",
              array = @ArraySchema(schema = @Schema(implementation = AddressRole.class)))
          @RequestParam(name = "role", required = false)
          List<AddressRole> roles,
      @Parameter(
              description =
                  "Roles that make an address match the search: an address holding any of them"
                      + " matches, as one matching q or countryCode does. Repeatable. An unknown"
                      + " value is refused with 400.",
              array = @ArraySchema(schema = @Schema(implementation = AddressRole.class)))
          @RequestParam(name = "searchRole", required = false)
          List<AddressRole> searchRoles) {
    OrganisationScope.authorise(
        RESOURCE_TYPE,
        AddressService.ADDRESS_ID,
        null,
        orgId,
        organisationId,
        AddressService.ADDRESS_NOT_FOUND);
    LogFields.withTenantMessage(
            log.atInfo(),
            NamedValuesText.of(
                "page", page,
                "pageSize", pageSize,
                "qPresent", q != null,
                "countryCodes", countryCodes,
                "roles", roles,
                "searchRoles", searchRoles))
        .log("Listing addresses");
    return addressService.list(
        organisationId,
        page,
        pageSize,
        new RequestedListFilters(q, countryCodes, roles, searchRoles));
  }

  /**
   * Creates an address in the caller's address book. {@code organisationId} is stamped from the
   * identity header, never from the body; server-assigned fields carried in the body are ignored,
   * not rejected.
   *
   * @param orgId the organisation scope from the path, authorised against the identity header
   * @param organisationId the caller's organisation id, from {@code Trade-Imports-Organisation-Id}
   * @param request the validated create body
   * @return 201 with the created address and a {@code Location} header
   */
  @PostMapping
  @Operation(
      operationId = "create-address",
      summary = "Create an address in the caller's address book")
  @ApiResponse(
      responseCode = "201",
      description = "Created",
      headers =
          @Header(
              name = "Location",
              description = "Absolute URI of the created address",
              schema = @Schema(type = "string")),
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON_VALUE,
              schema = @Schema(implementation = AddressResponse.class)))
  @ApiResponse(
      responseCode = "400",
      description = "Validation error, or a missing identity header",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema =
                  @Schema(
                      type = "object",
                      anyOf = {ValidationProblem.class, Problem.class})))
  @ApiResponse(
      responseCode = "404",
      description = "Path orgId does not match the caller's organisation header",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = Problem.class)))
  @ApiResponse(
      responseCode = "500",
      description = "Unexpected server error",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = Problem.class)))
  @Timed("controller.create.time")
  public ResponseEntity<AddressResponse> create(
      @PathVariable String orgId,
      @RequestHeader(IdentityHeaderFilter.ORGANISATION_ID_HEADER) String organisationId,
      @Valid @RequestBody AddressRequest request) {
    OrganisationScope.authorise(
        RESOURCE_TYPE,
        AddressService.ADDRESS_ID,
        null,
        orgId,
        organisationId,
        AddressService.ADDRESS_NOT_FOUND);
    log.info("Creating address");
    Address created = addressService.create(request, organisationId);
    URI location =
        ServletUriComponentsBuilder.fromCurrentRequest()
            .path("/{address-id}")
            .buildAndExpand(created.getId())
            .encode()
            .toUri();
    return ResponseEntity.created(location).body(addressMapper.toResponse(created));
  }

  /**
   * Fetches one address by id within the caller's organisation scope, tombstones included. A DELETED
   * address is returned with 200 and {@code deleted: true} so the caller can detect a deletion; an
   * unknown id, or one belonging to another organisation, is a 404 (existence is never leaked). A
   * 404 is therefore NOT a deletion signal: only the tombstone is.
   *
   * @param orgId the organisation scope from the path, authorised against the identity header
   * @param organisationId the caller's organisation id, from {@code Trade-Imports-Organisation-Id}
   * @param addressId the opaque address id from the path
   * @return 200 with the address (deleted false or true)
   */
  @GetMapping("/{address-id}")
  @Operation(operationId = "get-address", summary = "Fetch one address, including tombstones")
  @ApiResponse(
      responseCode = "200",
      description = "The address (deleted false or true)",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON_VALUE,
              schema = @Schema(implementation = AddressResponse.class)))
  @ApiResponse(
      responseCode = "404",
      description = "Unknown id, or an id outside the caller's organisation scope",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = Problem.class)))
  @ApiResponse(
      responseCode = "500",
      description = "Unexpected server error",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = Problem.class)))
  @Timed("controller.get.time")
  public AddressResponse get(
      @PathVariable String orgId,
      @RequestHeader(IdentityHeaderFilter.ORGANISATION_ID_HEADER) String organisationId,
      @PathVariable("address-id") String addressId) {
    OrganisationScope.authorise(
        RESOURCE_TYPE,
        AddressService.ADDRESS_ID,
        addressId,
        orgId,
        organisationId,
        AddressService.ADDRESS_NOT_FOUND);
    LogFields.withTenantMessage(
            log.atInfo(), NamedValuesText.of(AddressService.ADDRESS_ID, addressId))
        .log("Fetching address");
    Address address =
        addressService
            .get(addressId, organisationId)
            .orElseThrow(
                () ->
                    NotFoundException.addressNotFound(
                        AddressService.ADDRESS_ID,
                        addressId,
                        organisationId,
                        AddressService.ADDRESS_NOT_FOUND));
    return addressMapper.toResponse(address);
  }

  /**
   * Replaces an address's mutable fields (full representation replace). {@code modifiedAt} is bumped
   * on success (audit only). An unknown id, an id outside the caller's organisation, or a
   * soft-deleted tombstone all yield a 404 — tombstones are outside the caller's live set and
   * existence is never leaked.
   *
   * @param orgId the organisation scope from the path, authorised against the identity header
   * @param organisationId the caller's organisation id, from {@code Trade-Imports-Organisation-Id}
   * @param addressId the opaque address id from the path
   * @param request the validated update body
   * @return 200 with the updated address and its bumped {@code modifiedAt}
   */
  @PutMapping("/{address-id}")
  @Operation(operationId = "update-address", summary = "Replace an address's mutable fields")
  @ApiResponse(
      responseCode = "200",
      description = "Updated address with bumped modifiedAt",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON_VALUE,
              schema = @Schema(implementation = AddressResponse.class)))
  @ApiResponse(
      responseCode = "400",
      description = "Validation error, or a missing org header",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema =
                  @Schema(
                      type = "object",
                      anyOf = {ValidationProblem.class, Problem.class})))
  @ApiResponse(
      responseCode = "404",
      description = "Unknown id, an id outside the caller's organisation scope, or a tombstone",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = Problem.class)))
  @ApiResponse(
      responseCode = "409",
      description = "Concurrent update conflict",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = Problem.class)))
  @ApiResponse(
      responseCode = "500",
      description = "Unexpected server error",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = Problem.class)))
  @Timed("controller.update.time")
  public AddressResponse update(
      @PathVariable String orgId,
      @RequestHeader(IdentityHeaderFilter.ORGANISATION_ID_HEADER) String organisationId,
      @PathVariable("address-id") String addressId,
      @Valid @RequestBody AddressRequest request) {
    OrganisationScope.authorise(
        RESOURCE_TYPE,
        AddressService.ADDRESS_ID,
        addressId,
        orgId,
        organisationId,
        AddressService.ADDRESS_NOT_FOUND);
    LogFields.withTenantMessage(
            log.atInfo(), NamedValuesText.of(AddressService.ADDRESS_ID, addressId))
        .log("Replacing address");
    Address updated = addressService.update(addressId, request, organisationId);
    return addressMapper.toResponse(updated);
  }

  /**
   * Soft-deletes an address. The document is not removed: {@code status} flips to {@code DELETED}
   * and {@code modifiedAt} is bumped, and the tombstone stays fetchable by id so a deletion is
   * detectable. Idempotent — deleting an already-DELETED address is a 204 with no state change. An
   * unknown id, or one outside the caller's organisation, is a 404 (existence is never leaked).
   *
   * @param orgId the organisation scope from the path, authorised against the identity header
   * @param organisationId the caller's organisation id, from {@code Trade-Imports-Organisation-Id}
   * @param addressId the opaque address id from the path
   * @return 204 No Content (soft-deleted, or already deleted)
   */
  @DeleteMapping("/{address-id}")
  @Operation(operationId = "delete-address", summary = "Soft-delete an address (tombstone)")
  @ApiResponse(responseCode = "204", description = "Soft-deleted (or already deleted — idempotent)")
  @ApiResponse(
      responseCode = "400",
      description = "Missing org header",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = Problem.class)))
  @ApiResponse(
      responseCode = "404",
      description = "Unknown id, or an id outside the caller's organisation scope",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = Problem.class)))
  @ApiResponse(
      responseCode = "500",
      description = "Unexpected server error",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = Problem.class)))
  @Timed("controller.delete.time")
  public ResponseEntity<Void> delete(
      @PathVariable String orgId,
      @RequestHeader(IdentityHeaderFilter.ORGANISATION_ID_HEADER) String organisationId,
      @PathVariable("address-id") String addressId) {
    OrganisationScope.authorise(
        RESOURCE_TYPE,
        AddressService.ADDRESS_ID,
        addressId,
        orgId,
        organisationId,
        AddressService.ADDRESS_NOT_FOUND);
    LogFields.withTenantMessage(
            log.atInfo(), NamedValuesText.of(AddressService.ADDRESS_ID, addressId))
        .log("Deleting address");
    addressService.delete(addressId, organisationId);
    return ResponseEntity.noContent().build();
  }
}
