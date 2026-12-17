package uk.gov.defra.trade.imports.addressbook.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import uk.gov.defra.trade.imports.addressbook.address.Address;
import uk.gov.defra.trade.imports.addressbook.address.AddressController;
import uk.gov.defra.trade.imports.addressbook.address.AddressStatus;
import uk.gov.defra.trade.imports.addressbook.address.AddressRepository;
import uk.gov.defra.trade.imports.addressbook.testsupport.CapturedLogs;

class AddressDeleteIT extends IntegrationBase {

  @MockitoSpyBean private AddressRepository repository;

  @Test
  void delete_shouldReturn204AndTombstoneRow_whenAddressIsLive() throws Exception {
    Address saved = saveAddress(addressBuilder(ORGANISATION_ID, AddressStatus.ACTIVE));
    Instant createdAt = saved.getCreatedAt();
    Instant modifiedAtBeforeDelete = saved.getModifiedAt();

    deleteAddress(saved.getId())
        .andExpect(status().isNoContent());

    assertThat(repository.findByIdAndOrganisationId(saved.getId(), ORGANISATION_ID))
        .get()
        .satisfies(
            address -> {
              assertThat(address.getStatus()).isEqualTo(AddressStatus.DELETED);
              assertThat(address.getCreatedAt().toEpochMilli()).isEqualTo(createdAt.toEpochMilli());
              assertThat(address.getModifiedAt()).isAfter(modifiedAtBeforeDelete);
            });
  }

  @Test
  void delete_shouldExcludeFromListAndFlagDeletedOnGet_whenAddressIsTombstoned() throws Exception {
    Address saved = saveAddress(addressBuilder(ORGANISATION_ID, AddressStatus.ACTIVE));
    String id = saved.getId();

    deleteAddress(id)
        .andExpect(status().isNoContent());

    listAddresses()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalItems").value(0))
        .andExpect(jsonPath("$.items").isEmpty());

    getAddress(id)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id))
        .andExpect(jsonPath("$.deleted").value(true));
  }

  @Test
  void delete_shouldBeIdempotent204WithNoSecondSave_whenAlreadyDeleted() throws Exception {
    Address saved = saveAddress(addressBuilder(ORGANISATION_ID, AddressStatus.ACTIVE));
    String id = saved.getId();

    deleteAddress(id)
        .andExpect(status().isNoContent());
    clearInvocations(repository);
    Instant modifiedAtAfterFirstDelete =
        repository.findByIdAndOrganisationId(id, ORGANISATION_ID).orElseThrow().getModifiedAt();

    deleteAddress(id)
        .andExpect(status().isNoContent());

    verify(repository, never()).save(any());
    assertThat(repository.findByIdAndOrganisationId(id, ORGANISATION_ID))
        .get()
        .satisfies(
            address -> {
              assertThat(address.getStatus()).isEqualTo(AddressStatus.DELETED);
              assertThat(address.getModifiedAt()).isEqualTo(modifiedAtAfterFirstDelete);
            });
  }

  @Test
  void delete_shouldReturn404NotFoundProblem_whenIdIsUnknown() throws Exception {
    deleteAddress(UNKNOWN_ID)
        .andExpect(status().isNotFound())
        .andExpect(header().string("Content-Type", MediaType.APPLICATION_PROBLEM_JSON_VALUE))
        .andExpect(jsonPath("$.type").value("https://api.cdp.defra.cloud/problems/not-found"))
        .andExpect(jsonPath("$.status").value(404));
  }

  @Test
  void delete_shouldReturn404AndLeaveRowActive_whenCrossOrgPathUsed() throws Exception {
    Address saved = saveAddress(addressBuilder(ORGANISATION_ID, AddressStatus.ACTIVE));

    deleteAddressAs(OTHER_ORG, OTHER_ORG, saved.getId())
        .andExpect(status().isNotFound());

    assertThat(repository.findByIdAndOrganisationId(saved.getId(), ORGANISATION_ID))
        .get()
        .extracting(Address::getStatus)
        .isEqualTo(AddressStatus.ACTIVE);
  }

  @Test
  void delete_shouldReturn404AndLeaveRowActive_whenHeaderOrgMismatchesPath() throws Exception {
    Address saved = saveAddress(addressBuilder(ORGANISATION_ID, AddressStatus.ACTIVE));

    deleteAddressAs(ORGANISATION_ID, OTHER_ORG, saved.getId())
        .andExpect(status().isNotFound());

    assertThat(repository.findByIdAndOrganisationId(saved.getId(), ORGANISATION_ID))
        .get()
        .extracting(Address::getStatus)
        .isEqualTo(AddressStatus.ACTIVE);
  }

  @Test
  void delete_shouldPreventTombstoneResurrection_whenStaleSaveFollowsDelete() throws Exception {
    Address saved = saveAddress(addressBuilder(ORGANISATION_ID, AddressStatus.ACTIVE));
    Address stale =
        repository.findByIdAndOrganisationId(saved.getId(), ORGANISATION_ID).orElseThrow();

    deleteAddress(saved.getId())
        .andExpect(status().isNoContent());

    stale.setName("Resurrected");
    stale.setStatus(AddressStatus.ACTIVE);

    assertThatThrownBy(() -> repository.save(stale))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThat(repository.findByIdAndOrganisationId(saved.getId(), ORGANISATION_ID))
        .get()
        .extracting(Address::getStatus)
        .isEqualTo(AddressStatus.DELETED);
  }

  @Test
  void delete_shouldLogTheDeleteWithTheAddressId() throws Exception {
    Address saved = saveAddress(addressBuilder(ORGANISATION_ID, AddressStatus.ACTIVE));

    List<ILoggingEvent> lines =
        CapturedLogs.loggedBy(
            AddressController.class,
            () -> deleteAddress(saved.getId()).andExpect(status().isNoContent()));

    CapturedLogs.assertOneLineWithFields(
        lines,
        Level.INFO,
        "Deleting address",
        Map.of("tenant.message", "addressId " + saved.getId()));
  }
}
