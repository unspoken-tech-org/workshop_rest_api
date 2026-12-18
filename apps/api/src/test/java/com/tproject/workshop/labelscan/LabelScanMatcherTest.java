package com.tproject.workshop.labelscan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tproject.workshop.dto.customerdevice.CustomerDeviceSummaryResponse;
import com.tproject.workshop.labelscan.extractor.ExtractedField;
import com.tproject.workshop.labelscan.extractor.LabelExtractionResult;
import com.tproject.workshop.labelscan.extractor.LabelQualityIssue;
import com.tproject.workshop.repository.jdbc.LabelScanRepositoryJdbc;
import com.tproject.workshop.repository.jdbc.LabelScanRepositoryJdbc.CatalogEntry;
import com.tproject.workshop.service.CustomerDeviceQueries;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LabelScanMatcherTest {

    private static final int CUSTOMER = 7;
    private static final CatalogEntry BRAND = new CatalogEntry(10, "brastemp");
    private static final CatalogEntry MODEL = new CatalogEntry(20, "brm54");

    @Mock private LabelScanRepositoryJdbc repository;
    @Mock private CustomerDeviceQueries customerDeviceQueries;
    @InjectMocks private LabelScanMatcher matcher;

    @Test
    void shouldSkipEverything_whenQualityIssueIsPresent() {
        LabelScanMatcher.Result result =
                matcher.match(CUSTOMER, extraction("SN1", "Purificador", LabelQualityIssue.GLARE));

        assertThat(result.suggestion().brand().brandId()).isNull();
        assertThat(result.existingDevice().match()).isEqualTo("NONE");
        assertThat(result.serialOnOtherCustomer()).isFalse();
        verifyNoInteractions(repository, customerDeviceQueries);
    }

    @Test
    void shouldUseHistoryTypeFirst_thenNotQueryLabelType() {
        catalog();
        when(repository.findMostUsedType(10, 20))
                .thenReturn(Optional.of(new CatalogEntry(3, "geladeira")));
        when(customerDeviceQueries.listByCustomer(CUSTOMER)).thenReturn(List.of());

        LabelScanMatcher.Result result =
                matcher.match(CUSTOMER, extraction(null, "Purificador", null));

        assertThat(result.suggestion().type().typeId()).isEqualTo(3);
        verify(repository, never()).findTypeByNameKey(any());
        verify(repository, never()).serialExistsOnOtherCustomer(anyInt(), any());
    }

    @Test
    void shouldUseExactLabelTypeKey_whenNoHistory() {
        catalog();
        when(repository.findMostUsedType(10, 20)).thenReturn(Optional.empty());
        when(repository.findTypeByNameKey("purificadordeagua"))
                .thenReturn(Optional.of(new CatalogEntry(4, "purificador de água")));
        when(customerDeviceQueries.listByCustomer(CUSTOMER)).thenReturn(List.of());

        LabelScanMatcher.Result result =
                matcher.match(CUSTOMER, extraction(null, "Purificador de Água", null));

        assertThat(result.suggestion().type().value()).isEqualTo("purificador de água");
        verify(repository, never()).findAllTypes();
    }

    @Test
    void shouldMatchSerialBeforeModelAndReportOtherCustomer() {
        catalog();
        when(repository.findMostUsedType(10, 20)).thenReturn(Optional.empty());
        when(repository.findTypeByNameKey(any())).thenReturn(Optional.empty());
        when(repository.findAllTypes()).thenReturn(List.of());
        when(customerDeviceQueries.listByCustomer(CUSTOMER))
                .thenReturn(List.of(summary(1, null), summary(2, "  sn-1 ")));
        when(repository.findDeviceVoltages(CUSTOMER)).thenReturn(Map.of(2, "V220"));
        when(repository.serialExistsOnOtherCustomer(CUSTOMER, "SN-1")).thenReturn(true);

        LabelScanMatcher.Result result = matcher.match(CUSTOMER, extraction("SN-1", "x", null));

        assertThat(result.existingDevice().match()).isEqualTo("SERIAL");
        assertThat(result.existingDevice().candidates()).extracting(c -> c.id()).containsExactly(2);
        assertThat(result.existingDevice().candidates().get(0).voltage()).isEqualTo("V220");
        assertThat(result.serialOnOtherCustomer()).isTrue();
    }

    @Test
    void shouldReturnModelWithoutSerial_whenSerialDoesNotMatch() {
        catalog();
        when(repository.findMostUsedType(10, 20)).thenReturn(Optional.empty());
        when(customerDeviceQueries.listByCustomer(CUSTOMER))
                .thenReturn(List.of(summary(1, null), summary(2, "OTHER")));
        when(repository.findDeviceVoltages(CUSTOMER)).thenReturn(Map.of());
        when(repository.serialExistsOnOtherCustomer(CUSTOMER, "SN-1")).thenReturn(false);

        LabelScanMatcher.Result result = matcher.match(CUSTOMER, extraction("SN-1", null, null));

        assertThat(result.existingDevice().match()).isEqualTo("MODEL_WITHOUT_SERIAL");
        assertThat(result.existingDevice().candidates()).extracting(c -> c.id()).containsExactly(1);
        assertThat(result.existingDevice().candidates().get(0).voltage()).isNull();
    }

    @Test
    void shouldNormalizeInvalidVoltageToNull() {
        assertThat(LabelScanMatcher.canonicalVoltage("v127")).isEqualTo("V127");
        assertThat(LabelScanMatcher.canonicalVoltage("110V")).isNull();
    }

    private void catalog() {
        when(repository.findBrandByNameKey("brastemp")).thenReturn(Optional.of(BRAND));
        when(repository.findModelByNameKey("brm54")).thenReturn(Optional.of(MODEL));
    }

    private static LabelExtractionResult extraction(
            String serial, String labelType, LabelQualityIssue issue) {
        return new LabelExtractionResult(
                ExtractedField.of("Brastemp", 0.9),
                ExtractedField.of("BRM-54", 0.9),
                ExtractedField.of(labelType, 0.9),
                ExtractedField.of(serial, 0.9),
                ExtractedField.of("V127", 0.9),
                issue,
                null);
    }

    private static CustomerDeviceSummaryResponse summary(int id, String serial) {
        return new CustomerDeviceSummaryResponse(
                id,
                "AP-" + id,
                CUSTOMER,
                1,
                "t",
                10,
                "brastemp",
                20,
                "brm54",
                List.of(),
                null,
                serial,
                null,
                0,
                null,
                null,
                null,
                false,
                false,
                null,
                List.of());
    }
}
