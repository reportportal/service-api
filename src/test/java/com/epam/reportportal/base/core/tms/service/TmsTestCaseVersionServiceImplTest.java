package com.epam.reportportal.base.core.tms.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.tms.dto.TmsManualScenarioType;
import com.epam.reportportal.base.core.tms.dto.TmsRequirementRQ;
import com.epam.reportportal.base.core.tms.dto.TmsStepsManualScenarioRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTextManualScenarioRQ;
import com.epam.reportportal.base.core.tms.mapper.TmsTestCaseVersionMapper;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseVersionRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsManualScenario;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCase;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseDefaultVersionTestCaseId;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseVersion;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openapitools.jackson.nullable.JsonNullable;

@ExtendWith(MockitoExtension.class)
class TmsTestCaseVersionServiceImplTest {

  private static final Long PROJECT_ID = 1L;

  @Mock
  private TmsTestCaseVersionMapper tmsTestCaseVersionMapper;

  @Mock
  private TmsManualScenarioService tmsManualScenarioService;

  @Mock
  private TmsTestCaseVersionRepository tmsTestCaseVersionRepository;

  @InjectMocks
  private TmsTestCaseVersionServiceImpl sut;

  private TmsTestCase testCase;
  private TmsTextManualScenarioRQ textManualScenarioRQ;
  private TmsStepsManualScenarioRQ stepsManualScenarioRQ;
  private TmsTestCaseVersion testCaseVersion;
  private TmsManualScenario manualScenario;
  private TmsTestCase newTestCase;
  private TmsTestCaseVersion originalVersion;
  private TmsTestCaseVersion duplicatedVersion;
  private TmsManualScenario duplicatedManualScenario;

  @BeforeEach
  void setUp() {
    testCase = createTestCase();
    textManualScenarioRQ = createTextManualScenarioRQ();
    stepsManualScenarioRQ = createStepsManualScenarioRQ();
    testCaseVersion = createTestCaseVersion();
    manualScenario = createManualScenario();
    newTestCase = createNewTestCase();
    originalVersion = createOriginalVersion();
    duplicatedVersion = createDuplicatedVersion();
    duplicatedManualScenario = createDuplicatedManualScenario();
  }

  @Test
  void shouldCreateDefaultTestCaseVersionWithTextScenario() {
    // Given
    when(tmsTestCaseVersionMapper.createDefaultTestCaseVersion()).thenReturn(testCaseVersion);
    when(tmsManualScenarioService.createTmsManualScenario(PROJECT_ID, testCaseVersion,
        textManualScenarioRQ))
        .thenReturn(manualScenario);
    when(tmsTestCaseVersionRepository.save(testCaseVersion)).thenReturn(testCaseVersion);

    // When
    var result = sut.createDefaultTestCaseVersion(PROJECT_ID, testCase, textManualScenarioRQ);

    // Then
    assertNotNull(result);
    assertEquals(testCaseVersion, result);
    verify(tmsTestCaseVersionMapper).createDefaultTestCaseVersion();
    verify(tmsManualScenarioService).createTmsManualScenario(PROJECT_ID, testCaseVersion,
        textManualScenarioRQ);
    verify(tmsTestCaseVersionRepository).save(testCaseVersion);

    assertThat(testCase.getVersions()).contains(testCaseVersion);
    assertThat(testCaseVersion.getTestCase()).isEqualTo(testCase);
    assertThat(testCaseVersion.getManualScenario()).isEqualTo(manualScenario);
    assertThat(manualScenario.getTestCaseVersion()).isEqualTo(testCaseVersion);
  }

  @Test
  void shouldCreateDefaultTestCaseVersionWithStepsScenario() {
    // Given
    when(tmsTestCaseVersionMapper.createDefaultTestCaseVersion()).thenReturn(testCaseVersion);
    when(tmsManualScenarioService.createTmsManualScenario(PROJECT_ID, testCaseVersion,
        stepsManualScenarioRQ))
        .thenReturn(manualScenario);
    when(tmsTestCaseVersionRepository.save(testCaseVersion)).thenReturn(testCaseVersion);

    // When
    var result = sut.createDefaultTestCaseVersion(PROJECT_ID, testCase, stepsManualScenarioRQ);

    // Then
    assertNotNull(result);
    assertEquals(testCaseVersion, result);
    verify(tmsTestCaseVersionMapper).createDefaultTestCaseVersion();
    verify(tmsManualScenarioService).createTmsManualScenario(PROJECT_ID, testCaseVersion,
        stepsManualScenarioRQ);
    verify(tmsTestCaseVersionRepository).save(testCaseVersion);

    assertThat(testCase.getVersions()).contains(testCaseVersion);
    assertThat(testCaseVersion.getTestCase()).isEqualTo(testCase);
    assertThat(testCaseVersion.getManualScenario()).isEqualTo(manualScenario);
    assertThat(manualScenario.getTestCaseVersion()).isEqualTo(testCaseVersion);
  }

  @Test
  void shouldCreateDefaultTestCaseVersionWithoutManualScenario() {
    // Given
    when(tmsTestCaseVersionMapper.createDefaultTestCaseVersion()).thenReturn(testCaseVersion);
    when(tmsTestCaseVersionRepository.save(testCaseVersion)).thenReturn(testCaseVersion);

    // When
    var result = sut.createDefaultTestCaseVersion(PROJECT_ID, testCase, null);

    // Then
    assertNotNull(result);
    assertEquals(testCaseVersion, result);
    verify(tmsTestCaseVersionMapper).createDefaultTestCaseVersion();
    verify(tmsManualScenarioService, never()).createTmsManualScenario(any(Long.class), any(),
        any());
    verify(tmsTestCaseVersionRepository).save(testCaseVersion);

    assertThat(testCase.getVersions()).contains(testCaseVersion);
    assertThat(testCaseVersion.getTestCase()).isEqualTo(testCase);
    assertThat(testCaseVersion.getManualScenario()).isNull();
  }

  @Test
  void shouldUpdateExistingDefaultTestCaseVersion() {
    // Given
    var existingVersion = createExistingDefaultVersion();
    when(tmsTestCaseVersionRepository.findDefaultVersionByTestCaseId(testCase.getId()))
        .thenReturn(Optional.of(existingVersion));
    when(tmsManualScenarioService.updateTmsManualScenario(PROJECT_ID, existingVersion,
        textManualScenarioRQ))
        .thenReturn(manualScenario);
    when(tmsTestCaseVersionRepository.save(existingVersion)).thenReturn(existingVersion);

    // When
    var result = sut.updateDefaultTestCaseVersion(PROJECT_ID, testCase, textManualScenarioRQ);

    // Then
    assertNotNull(result);
    assertEquals(existingVersion, result);
    verify(tmsTestCaseVersionRepository).findDefaultVersionByTestCaseId(testCase.getId());
    verify(tmsManualScenarioService).updateTmsManualScenario(PROJECT_ID, existingVersion,
        textManualScenarioRQ);
    verify(tmsTestCaseVersionRepository).save(existingVersion);

    assertThat(existingVersion.getManualScenario()).isEqualTo(manualScenario);
  }

  @Test
  void shouldUpdateExistingDefaultTestCaseVersionWithoutManualScenario() {
    // Given
    var existingVersion = createExistingDefaultVersion();
    when(tmsTestCaseVersionRepository.findDefaultVersionByTestCaseId(testCase.getId()))
        .thenReturn(Optional.of(existingVersion));

    // When
    var result = sut.updateDefaultTestCaseVersion(PROJECT_ID, testCase, null);

    // Then
    assertNotNull(result);
    assertEquals(existingVersion, result);
    verify(tmsTestCaseVersionRepository).findDefaultVersionByTestCaseId(testCase.getId());
    verify(tmsManualScenarioService, never()).updateTmsManualScenario(any(Long.class), any(),
        any());
    verify(tmsTestCaseVersionRepository, never()).save(any());
  }

  @Test
  void shouldCreateNewDefaultVersionWhenNoneExists() {
    // Given
    when(tmsTestCaseVersionRepository.findDefaultVersionByTestCaseId(testCase.getId()))
        .thenReturn(Optional.empty());
    when(tmsTestCaseVersionMapper.createDefaultTestCaseVersion()).thenReturn(testCaseVersion);
    when(tmsManualScenarioService.createTmsManualScenario(PROJECT_ID, testCaseVersion,
        textManualScenarioRQ))
        .thenReturn(manualScenario);
    when(tmsTestCaseVersionRepository.save(testCaseVersion)).thenReturn(testCaseVersion);

    // When
    var result = sut.updateDefaultTestCaseVersion(PROJECT_ID, testCase, textManualScenarioRQ);

    // Then
    assertNotNull(result);
    assertEquals(testCaseVersion, result);
    verify(tmsTestCaseVersionRepository).findDefaultVersionByTestCaseId(testCase.getId());
    verify(tmsTestCaseVersionMapper).createDefaultTestCaseVersion();
    verify(tmsManualScenarioService).createTmsManualScenario(PROJECT_ID, testCaseVersion,
        textManualScenarioRQ);
    verify(tmsTestCaseVersionRepository).save(testCaseVersion);
  }

  @Test
  void shouldPatchExistingDefaultTestCaseVersion() {
    // Given
    var existingVersion = createExistingDefaultVersion();
    when(tmsTestCaseVersionRepository.findDefaultVersionByTestCaseId(testCase.getId()))
        .thenReturn(Optional.of(existingVersion));
    when(tmsManualScenarioService.patchTmsManualScenario(PROJECT_ID, existingVersion,
        textManualScenarioRQ))
        .thenReturn(manualScenario);
    when(tmsTestCaseVersionRepository.save(existingVersion)).thenReturn(existingVersion);

    // When
    var result = sut.patchDefaultTestCaseVersion(PROJECT_ID, testCase, textManualScenarioRQ);

    // Then
    assertNotNull(result);
    assertEquals(existingVersion, result);
    verify(tmsTestCaseVersionRepository).findDefaultVersionByTestCaseId(testCase.getId());
    verify(tmsManualScenarioService).patchTmsManualScenario(PROJECT_ID, existingVersion,
        textManualScenarioRQ);
    verify(tmsTestCaseVersionRepository).save(existingVersion);

    assertThat(existingVersion.getManualScenario()).isEqualTo(manualScenario);
  }

  @Test
  void shouldPatchExistingDefaultTestCaseVersionWithoutManualScenario() {
    // Given
    var existingVersion = createExistingDefaultVersion();
    when(tmsTestCaseVersionRepository.findDefaultVersionByTestCaseId(testCase.getId()))
        .thenReturn(Optional.of(existingVersion));

    // When
    var result = sut.patchDefaultTestCaseVersion(PROJECT_ID, testCase, null);

    // Then
    assertNotNull(result);
    assertEquals(existingVersion, result);
    verify(tmsTestCaseVersionRepository).findDefaultVersionByTestCaseId(testCase.getId());
    verify(tmsManualScenarioService, never()).patchTmsManualScenario(any(Long.class), any(), any());
    verify(tmsTestCaseVersionRepository, never()).save(any());
  }

  @Test
  void shouldThrowNotFoundExceptionWhenPatchingNonExistentDefaultVersion() {
    // Given
    when(tmsTestCaseVersionRepository.findDefaultVersionByTestCaseId(testCase.getId()))
        .thenReturn(Optional.empty());

    // When & Then
    var exception = assertThrows(ReportPortalException.class, () ->
        sut.patchDefaultTestCaseVersion(PROJECT_ID, testCase, textManualScenarioRQ));

    assertThat(exception.getMessage()).contains("Default test case version for test case");
    verify(tmsTestCaseVersionRepository).findDefaultVersionByTestCaseId(testCase.getId());
    verify(tmsTestCaseVersionRepository, never()).save(any());
  }

  @Test
  void shouldDeleteAllByTestCaseId() {
    // When
    sut.deleteAllByTestCaseId(123L);

    // Then
    verify(tmsManualScenarioService).deleteAllByTestCaseId(123L);
    verify(tmsTestCaseVersionRepository).deleteAllByTestCaseId(123L);
  }

  @Test
  void shouldDeleteAllByTestCaseIds() {
    // Given
    var testCaseIds = List.of(1L, 2L, 3L);

    // When
    sut.deleteAllByTestCaseIds(testCaseIds);

    // Then
    verify(tmsManualScenarioService).deleteAllByTestCaseIds(testCaseIds);
    verify(tmsTestCaseVersionRepository).deleteAllByTestCaseIds(testCaseIds);
  }

  @Test
  void shouldNotDeleteWhenTestCaseIdsIsEmpty() {
    // When
    sut.deleteAllByTestCaseIds(Collections.emptyList());

    // Then
    verify(tmsManualScenarioService, never()).deleteAllByTestCaseIds(any());
    verify(tmsTestCaseVersionRepository, never()).deleteAllByTestCaseIds(any());
  }

  @Test
  void shouldNotDeleteWhenTestCaseIdsIsNull() {
    // When
    sut.deleteAllByTestCaseIds(null);

    // Then
    verify(tmsManualScenarioService, never()).deleteAllByTestCaseIds(any());
    verify(tmsTestCaseVersionRepository, never()).deleteAllByTestCaseIds(any());
  }

  @Test
  void shouldDeleteAllByTestFolderId() {
    // When
    sut.deleteAllByTestFolderId(1L, 123L);

    // Then
    verify(tmsManualScenarioService).deleteAllByTestFolderId(1L, 123L);
    verify(tmsTestCaseVersionRepository).deleteTestCaseVersionsByTestFolderId(1L, 123L);
  }

  @Test
  void shouldGetDefaultVersion() {
    // Given
    var testCaseId = 123L;
    var defaultVersion = createExistingDefaultVersion();
    when(tmsTestCaseVersionRepository.findDefaultVersionByTestCaseId(testCaseId))
        .thenReturn(Optional.of(defaultVersion));

    // When
    var result = sut.getDefaultVersion(testCaseId);

    // Then
    assertNotNull(result);
    assertEquals(defaultVersion, result);
    verify(tmsTestCaseVersionRepository).findDefaultVersionByTestCaseId(testCaseId);
  }

  @Test
  void shouldThrowNotFoundExceptionWhenDefaultVersionNotFound() {
    // Given
    var testCaseId = 123L;
    when(tmsTestCaseVersionRepository.findDefaultVersionByTestCaseId(testCaseId))
        .thenReturn(Optional.empty());

    // When & Then
    var exception = assertThrows(ReportPortalException.class, () ->
        sut.getDefaultVersion(testCaseId));

    assertThat(exception.getMessage()).contains("Default test case version for test case: 123");
    verify(tmsTestCaseVersionRepository).findDefaultVersionByTestCaseId(testCaseId);
  }

  @Test
  void shouldGetDefaultVersions() {
    // Given
    var testCaseIds = List.of(1L, 2L, 3L);
    var version1 = createTestCaseVersion();
    version1.setId(1L);
    var version2 = createTestCaseVersion();
    version2.setId(2L);
    var version3 = createTestCaseVersion();
    version3.setId(3L);

    var defaultVersionsData = List.of(
        createTestCaseDefaultVersionTestCaseId(1L, version1),
        createTestCaseDefaultVersionTestCaseId(2L, version2),
        createTestCaseDefaultVersionTestCaseId(3L, version3)
    );

    when(tmsTestCaseVersionRepository.findDefaultVersionsByTestCaseIds(testCaseIds))
        .thenReturn(defaultVersionsData);

    // When
    var result = sut.getDefaultVersions(testCaseIds);

    // Then
    assertNotNull(result);
    assertEquals(3, result.size());
    assertEquals(version1, result.get(1L));
    assertEquals(version2, result.get(2L));
    assertEquals(version3, result.get(3L));
    verify(tmsTestCaseVersionRepository).findDefaultVersionsByTestCaseIds(testCaseIds);
  }

  @Test
  void shouldReturnEmptyMapWhenDefaultVersionsNotFound() {
    // Given
    var testCaseIds = List.of(1L, 2L, 3L);
    when(tmsTestCaseVersionRepository.findDefaultVersionsByTestCaseIds(testCaseIds))
        .thenReturn(null);

    // When
    var result = sut.getDefaultVersions(testCaseIds);

    // Then
    assertNotNull(result);
    assertEquals(0, result.size());
    verify(tmsTestCaseVersionRepository).findDefaultVersionsByTestCaseIds(testCaseIds);
  }

  @Test
  void shouldReturnEmptyMapWhenDefaultVersionsIsEmptyList() {
    // Given
    var testCaseIds = List.of(1L, 2L, 3L);
    when(tmsTestCaseVersionRepository.findDefaultVersionsByTestCaseIds(testCaseIds))
        .thenReturn(Collections.emptyList());

    // When
    var result = sut.getDefaultVersions(testCaseIds);

    // Then
    assertNotNull(result);
    assertEquals(0, result.size());
    verify(tmsTestCaseVersionRepository).findDefaultVersionsByTestCaseIds(testCaseIds);
  }

  @Test
  void shouldDuplicateDefaultVersionWithManualScenario() {
    // Given
    originalVersion.setManualScenario(manualScenario);

    when(tmsTestCaseVersionMapper.duplicateDefaultTestCaseVersion(originalVersion, newTestCase))
        .thenReturn(duplicatedVersion);
    when(tmsManualScenarioService.duplicateManualScenario(duplicatedVersion, manualScenario))
        .thenReturn(duplicatedManualScenario);
    when(tmsTestCaseVersionRepository.save(duplicatedVersion)).thenReturn(duplicatedVersion);

    // When
    var result = sut.duplicateDefaultVersion(newTestCase, originalVersion);

    // Then
    assertNotNull(result);
    assertEquals(duplicatedVersion, result);

    verify(tmsTestCaseVersionMapper).duplicateDefaultTestCaseVersion(originalVersion, newTestCase);
    verify(tmsManualScenarioService).duplicateManualScenario(duplicatedVersion, manualScenario);
    verify(tmsTestCaseVersionRepository).save(duplicatedVersion);

    assertThat(newTestCase.getVersions()).contains(duplicatedVersion);
    assertThat(duplicatedVersion.getManualScenario()).isEqualTo(duplicatedManualScenario);
  }

  @Test
  void shouldDuplicateDefaultVersionWithoutManualScenario() {
    // Given
    originalVersion.setManualScenario(null);

    when(tmsTestCaseVersionMapper.duplicateDefaultTestCaseVersion(originalVersion, newTestCase))
        .thenReturn(duplicatedVersion);
    when(tmsTestCaseVersionRepository.save(duplicatedVersion)).thenReturn(duplicatedVersion);

    // When
    var result = sut.duplicateDefaultVersion(newTestCase, originalVersion);

    // Then
    assertNotNull(result);
    assertEquals(duplicatedVersion, result);

    verify(tmsTestCaseVersionMapper).duplicateDefaultTestCaseVersion(originalVersion, newTestCase);
    verify(tmsManualScenarioService, never()).duplicateManualScenario(any(), any());
    verify(tmsTestCaseVersionRepository).save(duplicatedVersion);

    assertThat(newTestCase.getVersions()).contains(duplicatedVersion);
    assertThat(duplicatedVersion.getManualScenario()).isNull();
  }

  @Test
  void shouldFindDefaultByTestCaseId() {
    // Given
    var testCaseId = 123L;
    var defaultVersion = createExistingDefaultVersion();
    when(tmsTestCaseVersionRepository.findDefaultVersionByTestCaseId(testCaseId))
        .thenReturn(Optional.of(defaultVersion));

    // When
    var result = sut.findDefaultByTestCaseId(testCaseId);

    // Then
    assertThat(result).isPresent();
    assertThat(result.get()).isEqualTo(defaultVersion);
    verify(tmsTestCaseVersionRepository).findDefaultVersionByTestCaseId(testCaseId);
  }

  @Test
  void shouldReturnEmptyOptionalWhenDefaultVersionNotFoundByTestCaseId() {
    // Given
    var testCaseId = 123L;
    when(tmsTestCaseVersionRepository.findDefaultVersionByTestCaseId(testCaseId))
        .thenReturn(Optional.empty());

    // When
    var result = sut.findDefaultByTestCaseId(testCaseId);

    // Then
    assertThat(result).isEmpty();
    verify(tmsTestCaseVersionRepository).findDefaultVersionByTestCaseId(testCaseId);
  }

  @Test
  void shouldFindDefaultVersionIdByTestCaseId() {
    // Given
    var testCaseId = 123L;
    var versionId = 456L;
    var defaultVersion = createExistingDefaultVersion();
    defaultVersion.setId(versionId);
    when(tmsTestCaseVersionRepository.findDefaultVersionByTestCaseId(testCaseId))
        .thenReturn(Optional.of(defaultVersion));

    // When
    var result = sut.findDefaultVersionIdByTestCaseId(testCaseId);

    // Then
    assertThat(result).isPresent();
    assertThat(result.get()).isEqualTo(versionId);
    verify(tmsTestCaseVersionRepository).findDefaultVersionByTestCaseId(testCaseId);
  }

  @Test
  void shouldReturnEmptyOptionalWhenDefaultVersionIdNotFoundByTestCaseId() {
    // Given
    var testCaseId = 123L;
    when(tmsTestCaseVersionRepository.findDefaultVersionByTestCaseId(testCaseId))
        .thenReturn(Optional.empty());

    // When
    var result = sut.findDefaultVersionIdByTestCaseId(testCaseId);

    // Then
    assertThat(result).isEmpty();
    verify(tmsTestCaseVersionRepository).findDefaultVersionByTestCaseId(testCaseId);
  }

  // Helper methods
  private TmsTestCase createTestCase() {
    var testCase = new TmsTestCase();
    testCase.setId(1L);
    testCase.setName("Test Case");
    testCase.setVersions(new HashSet<>());
    return testCase;
  }

  private TmsTestCase createNewTestCase() {
    var testCase = new TmsTestCase();
    testCase.setId(2L);
    testCase.setName("New Test Case");
    testCase.setVersions(new HashSet<>());
    return testCase;
  }

  private TmsTextManualScenarioRQ createTextManualScenarioRQ() {
    return TmsTextManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.TEXT)
        .executionEstimationTime(JsonNullable.of(30))
        .requirements(List.of(TmsRequirementRQ.builder().id("req-1").value("http://requirements.com").build()))
        .instructions("Test instructions")
        .expectedResult("Expected result")
        .build();
  }

  private TmsStepsManualScenarioRQ createStepsManualScenarioRQ() {
    return TmsStepsManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.STEPS)
        .executionEstimationTime(JsonNullable.of(45))
        .requirements(List.of(TmsRequirementRQ.builder().id("req-1").value("http://requirements.com").build()))
        .steps(Collections.emptyList())
        .build();
  }

  private TmsTestCaseVersion createTestCaseVersion() {
    var version = new TmsTestCaseVersion();
    version.setId(1L);
    version.setName("Default Version");
    version.setDefault(true);
    return version;
  }

  private TmsTestCaseVersion createExistingDefaultVersion() {
    var version = new TmsTestCaseVersion();
    version.setId(99L);
    version.setName("Existing Default Version");
    version.setDefault(true);
    return version;
  }

  private TmsTestCaseVersion createOriginalVersion() {
    var version = new TmsTestCaseVersion();
    version.setId(100L);
    version.setName("Original Version");
    version.setDefault(true);
    return version;
  }

  private TmsTestCaseVersion createDuplicatedVersion() {
    var version = new TmsTestCaseVersion();
    version.setId(101L);
    version.setName("Duplicated Version");
    version.setDefault(true);
    return version;
  }

  private TmsManualScenario createManualScenario() {
    var scenario = new TmsManualScenario();
    scenario.setId(1L);
    return scenario;
  }

  private TmsManualScenario createDuplicatedManualScenario() {
    var scenario = new TmsManualScenario();
    scenario.setId(2L);
    return scenario;
  }

  private TmsTestCaseDefaultVersionTestCaseId createTestCaseDefaultVersionTestCaseId(
      Long testCaseId, TmsTestCaseVersion version) {
    var defaultVersionTestCaseId = new TmsTestCaseDefaultVersionTestCaseId();
    defaultVersionTestCaseId.setTestCaseId(testCaseId);
    defaultVersionTestCaseId.setTestCaseVersion(version);
    return defaultVersionTestCaseId;
  }
}
