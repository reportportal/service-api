package com.epam.reportportal.base.core.tms.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.tms.dto.TmsRequirementRQ;
import com.epam.reportportal.base.core.tms.mapper.TmsManualScenarioRequirementMapper;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsManualScenarioRequirementRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsManualScenario;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsManualScenarioRequirement;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TmsManualScenarioRequirementServiceImplTest {

  @Mock
  private TmsManualScenarioRequirementRepository tmsManualScenarioRequirementRepository;

  @Mock
  private TmsManualScenarioRequirementMapper tmsManualScenarioRequirementMapper;

  @InjectMocks
  private TmsManualScenarioRequirementServiceImpl tmsManualScenarioRequirementService;

  @Captor
  private ArgumentCaptor<List<TmsManualScenarioRequirement>> requirementsCaptor;

  private TmsManualScenario manualScenario;

  @BeforeEach
  void setUp() {
    manualScenario = createManualScenario();
  }

  // ===== CREATE =====

  @Test
  void shouldCreateRequirements() {
    // Given
    var requirementRQ1 = TmsRequirementRQ.builder().id("REQ-001").value("Requirement 1").build();
    var requirementRQ2 = TmsRequirementRQ.builder().id("REQ-002").value("Requirement 2").build();
    var requirements = List.of(requirementRQ1, requirementRQ2);

    var entity1 = createRequirementEntity("REQ-001", "Requirement 1");
    var entity2 = createRequirementEntity("REQ-002", "Requirement 2");
    var savedEntities = List.of(entity1, entity2);

    when(tmsManualScenarioRequirementRepository.findAllById(any()))
        .thenReturn(Collections.emptyList());
    when(tmsManualScenarioRequirementMapper.toEntity(requirementRQ1)).thenReturn(entity1);
    when(tmsManualScenarioRequirementMapper.toEntity(requirementRQ2)).thenReturn(entity2);
    when(tmsManualScenarioRequirementRepository.saveAll(anyList())).thenReturn(savedEntities);

    // When
    tmsManualScenarioRequirementService.createRequirements(manualScenario, requirements);

    // Then
    verify(tmsManualScenarioRequirementMapper).toEntity(requirementRQ1);
    verify(tmsManualScenarioRequirementMapper).toEntity(requirementRQ2);
    verify(tmsManualScenarioRequirementRepository).saveAll(requirementsCaptor.capture());

    var savedRequirements = requirementsCaptor.getValue();
    assertThat(savedRequirements).hasSize(2);

    // Verify number assignment
    assertThat(savedRequirements.get(0).getNumber()).isEqualTo(0);
    assertThat(savedRequirements.get(1).getNumber()).isEqualTo(1);

    // Verify manual scenario assignment
    savedRequirements.forEach(req -> assertThat(req.getManualScenario()).isEqualTo(manualScenario));
  }

  @Test
  void shouldCreateRequirementsWithExistingEntity() {
    // Given
    var requirementRQ = TmsRequirementRQ.builder().id("REQ-001").value("Updated Value").build();
    var requirements = List.of(requirementRQ);

    var existingEntity = createRequirementEntity("REQ-001", "Old Value");
    existingEntity.setManualScenario(manualScenario);
    existingEntity.setNumber(5); // Old number

    when(tmsManualScenarioRequirementRepository.findAllById(any()))
        .thenReturn(List.of(existingEntity));
    when(tmsManualScenarioRequirementRepository.saveAll(anyList()))
        .thenReturn(List.of(existingEntity));

    // When
    tmsManualScenarioRequirementService.createRequirements(manualScenario, requirements);

    // Then
    verify(tmsManualScenarioRequirementMapper, never()).toEntity(any());
    verify(tmsManualScenarioRequirementRepository).saveAll(requirementsCaptor.capture());

    var savedRequirements = requirementsCaptor.getValue();
    assertThat(savedRequirements).hasSize(1);
    assertThat(savedRequirements.get(0).getValue()).isEqualTo("Updated Value");
    assertThat(savedRequirements.get(0).getNumber()).isEqualTo(0); // Number reset to 0
    assertThat(savedRequirements.get(0).getManualScenario()).isEqualTo(manualScenario);
  }

  @Test
  void shouldRejectCreateWithRequirementIdOfAnotherScenario() {
    var requirementRQ = TmsRequirementRQ.builder().id("REQ-001").value("Hijack").build();
    var foreignEntity = createRequirementEntity("REQ-001", "Foreign Value");
    var otherScenario = new TmsManualScenario();
    otherScenario.setId(999L);
    foreignEntity.setManualScenario(otherScenario);

    when(tmsManualScenarioRequirementRepository.findAllById(any()))
        .thenReturn(List.of(foreignEntity));

    var exception = assertThrows(ReportPortalException.class,
        () -> tmsManualScenarioRequirementService.createRequirements(manualScenario,
            List.of(requirementRQ)));

    assertEquals(ErrorType.RESOURCE_ALREADY_EXISTS, exception.getErrorType());
    assertThat(foreignEntity.getManualScenario()).isEqualTo(otherScenario);
    assertThat(foreignEntity.getValue()).isEqualTo("Foreign Value");
    verify(tmsManualScenarioRequirementRepository, never()).saveAll(any());
  }

  @Test
  void shouldRejectBatchCreateWithRequirementIdOfAnotherScenario() {
    var requirementRQ = TmsRequirementRQ.builder().id("REQ-001").value("Hijack").build();
    var foreignEntity = createRequirementEntity("REQ-001", "Foreign Value");
    var otherScenario = new TmsManualScenario();
    otherScenario.setId(999L);
    foreignEntity.setManualScenario(otherScenario);

    when(tmsManualScenarioRequirementRepository.findAllById(any()))
        .thenReturn(List.of(foreignEntity));

    assertThrows(ReportPortalException.class,
        () -> tmsManualScenarioRequirementService.createRequirementsBatch(
            List.of(manualScenario), List.of(List.of(requirementRQ))));

    assertThat(foreignEntity.getManualScenario()).isEqualTo(otherScenario);
    verify(tmsManualScenarioRequirementRepository, never()).saveAll(any());
  }

  @Test
  void shouldNotCreateRequirementsWhenListIsNull() {
    // When
    tmsManualScenarioRequirementService.createRequirements(manualScenario, null);

    // Then
    verify(tmsManualScenarioRequirementRepository, never()).saveAll(any());
  }

  @Test
  void shouldNotCreateRequirementsWhenListIsEmpty() {
    // When
    tmsManualScenarioRequirementService.createRequirements(manualScenario, Collections.emptyList());

    // Then
    verify(tmsManualScenarioRequirementRepository, never()).saveAll(any());
  }

  // ===== UPDATE =====

  @Test
  void shouldUpdateRequirements() {
    // Given
    var existingReq1 = createRequirementEntity("REQ-OLD-1", "Old Requirement 1");
    var existingReq2 = createRequirementEntity("REQ-OLD-2", "Old Requirement 2");
    manualScenario.setRequirements(new ArrayList<>(List.of(existingReq1, existingReq2)));

    var requirementRQ = TmsRequirementRQ.builder().id("REQ-NEW").value("New Requirement").build();
    var requirements = List.of(requirementRQ);
    var entity = createRequirementEntity("REQ-NEW", "New Requirement");

    when(tmsManualScenarioRequirementRepository.findAllById(any()))
        .thenReturn(Collections.emptyList());
    when(tmsManualScenarioRequirementMapper.toEntity(requirementRQ)).thenReturn(entity);
    when(tmsManualScenarioRequirementRepository.saveAll(anyList())).thenReturn(List.of(entity));

    // When
    tmsManualScenarioRequirementService.updateRequirements(manualScenario, requirements);

    // Then
    verify(tmsManualScenarioRequirementRepository).deleteAll(requirementsCaptor.capture());
    var deletedRequirements = requirementsCaptor.getValue();
    assertThat(deletedRequirements).containsExactlyInAnyOrder(existingReq1, existingReq2);

    verify(tmsManualScenarioRequirementRepository).saveAll(anyList());
  }

  @Test
  void shouldUpdateRequirementsWhenNoExistingRequirements() {
    // Given
    manualScenario.setRequirements(null);

    var requirementRQ = TmsRequirementRQ.builder().id("REQ-NEW").value("New Requirement").build();
    var requirements = List.of(requirementRQ);
    var entity = createRequirementEntity("REQ-NEW", "New Requirement");

    when(tmsManualScenarioRequirementRepository.findAllById(any()))
        .thenReturn(Collections.emptyList());
    when(tmsManualScenarioRequirementMapper.toEntity(requirementRQ)).thenReturn(entity);
    when(tmsManualScenarioRequirementRepository.saveAll(anyList())).thenReturn(List.of(entity));

    // When
    tmsManualScenarioRequirementService.updateRequirements(manualScenario, requirements);

    // Then
    verify(tmsManualScenarioRequirementRepository, never()).deleteAll(any());
    verify(tmsManualScenarioRequirementRepository).saveAll(requirementsCaptor.capture());

    var savedRequirements = requirementsCaptor.getValue();
    assertThat(savedRequirements).hasSize(1);
  }

  @Test
  void shouldUpdateRequirementsWhenExistingRequirementsEmpty() {
    // Given
    manualScenario.setRequirements(new ArrayList<>());

    var requirementRQ = TmsRequirementRQ.builder().id("REQ-NEW").value("New Requirement").build();
    var requirements = List.of(requirementRQ);
    var entity = createRequirementEntity("REQ-NEW", "New Requirement");

    when(tmsManualScenarioRequirementRepository.findAllById(any()))
        .thenReturn(Collections.emptyList());
    when(tmsManualScenarioRequirementMapper.toEntity(requirementRQ)).thenReturn(entity);
    when(tmsManualScenarioRequirementRepository.saveAll(anyList())).thenReturn(List.of(entity));

    // When
    tmsManualScenarioRequirementService.updateRequirements(manualScenario, requirements);

    // Then
    verify(tmsManualScenarioRequirementRepository, never()).deleteAll(any());
    verify(tmsManualScenarioRequirementRepository).saveAll(requirementsCaptor.capture());

    var savedRequirements = requirementsCaptor.getValue();
    assertThat(savedRequirements).hasSize(1);
  }

  @Test
  void shouldDeleteExistingRequirementsOnUpdateWithNull() {
    // Given
    var existingReq = createRequirementEntity("REQ-OLD", "Old Requirement");
    manualScenario.setRequirements(new ArrayList<>(List.of(existingReq)));

    // When
    tmsManualScenarioRequirementService.updateRequirements(manualScenario, null);

    // Then
    verify(tmsManualScenarioRequirementRepository).deleteAll(requirementsCaptor.capture());
    var deletedRequirements = requirementsCaptor.getValue();
    assertThat(deletedRequirements).containsExactly(existingReq);

    verify(tmsManualScenarioRequirementRepository, never()).saveAll(any());
  }

  @Test
  void shouldDeleteExistingRequirementsOnUpdateWithEmptyList() {
    // Given
    var existingReq = createRequirementEntity("REQ-OLD", "Old Requirement");
    manualScenario.setRequirements(new ArrayList<>(List.of(existingReq)));

    // When
    tmsManualScenarioRequirementService.updateRequirements(manualScenario, Collections.emptyList());

    // Then
    verify(tmsManualScenarioRequirementRepository).deleteAll(requirementsCaptor.capture());
    var deletedRequirements = requirementsCaptor.getValue();
    assertThat(deletedRequirements).containsExactly(existingReq);

    verify(tmsManualScenarioRequirementRepository, never()).saveAll(any());
  }

  // ===== PATCH =====

  @Test
  void shouldPatchRequirementsWithNewEntries() {
    // Given
    var requirementRQ = TmsRequirementRQ.builder().id("REQ-NEW").value("New Requirement").build();
    var requirements = List.of(requirementRQ);
    var entity = createRequirementEntity("REQ-NEW", "New Requirement");

    var existingReq1 = createRequirementEntity("REQ-001", "Existing 1");
    existingReq1.setNumber(0);
    var existingReq2 = createRequirementEntity("REQ-002", "Existing 2");
    existingReq2.setNumber(1);

    manualScenario.setRequirements(new ArrayList<>());

    when(tmsManualScenarioRequirementRepository.findByManualScenarioIdOrderByNumberAsc(
        manualScenario.getId())).thenReturn(List.of(existingReq1, existingReq2));
    when(tmsManualScenarioRequirementRepository.existsById("REQ-NEW")).thenReturn(false);
    when(tmsManualScenarioRequirementMapper.toEntity(requirementRQ)).thenReturn(entity);
    when(tmsManualScenarioRequirementRepository.saveAll(anyList())).thenReturn(List.of(entity));

    // When
    tmsManualScenarioRequirementService.patchRequirements(manualScenario, requirements);

    // Then
    verify(tmsManualScenarioRequirementRepository).saveAll(requirementsCaptor.capture());
    var savedRequirements = requirementsCaptor.getValue();
    assertThat(savedRequirements).hasSize(1);
    assertThat(savedRequirements.get(0).getId()).isEqualTo("REQ-NEW");
    assertThat(savedRequirements.get(0).getNumber()).isEqualTo(2); // maxNumber was 1, so next is 2
    assertThat(savedRequirements.get(0).getManualScenario()).isEqualTo(manualScenario);
  }

  @Test
  void shouldPatchRequirementsUpdatingExistingValue() {
    // Given
    var requirementRQ = TmsRequirementRQ.builder().id("REQ-001").value("Updated Value").build();
    var requirements = List.of(requirementRQ);
    var existingEntity = createRequirementEntity("REQ-001", "Old Value");
    existingEntity.setManualScenario(manualScenario);
    existingEntity.setNumber(0);

    manualScenario.setRequirements(new ArrayList<>());

    when(tmsManualScenarioRequirementRepository.findByManualScenarioIdOrderByNumberAsc(
        manualScenario.getId())).thenReturn(List.of(existingEntity));
    when(tmsManualScenarioRequirementRepository.saveAll(anyList()))
        .thenReturn(List.of(existingEntity));

    // When
    tmsManualScenarioRequirementService.patchRequirements(manualScenario, requirements);

    // Then
    verify(tmsManualScenarioRequirementMapper, never()).toEntity(any());
    verify(tmsManualScenarioRequirementRepository).saveAll(requirementsCaptor.capture());

    var savedRequirements = requirementsCaptor.getValue();
    assertThat(savedRequirements).hasSize(1);
    assertThat(savedRequirements.get(0).getValue()).isEqualTo("Updated Value");
    assertThat(savedRequirements.get(0).getNumber()).isEqualTo(0); // Number preserved
  }

  @Test
  void shouldRejectPatchWithRequirementIdOfAnotherScenario() {
    // Given
    var requirementRQ = TmsRequirementRQ.builder().id("REQ-GLOBAL").value("Global Value").build();
    var requirements = List.of(requirementRQ);

    manualScenario.setRequirements(new ArrayList<>());

    when(tmsManualScenarioRequirementRepository.findByManualScenarioIdOrderByNumberAsc(
        manualScenario.getId())).thenReturn(Collections.emptyList());
    when(tmsManualScenarioRequirementRepository.existsById("REQ-GLOBAL")).thenReturn(true);

    // When
    var exception = assertThrows(ReportPortalException.class,
        () -> tmsManualScenarioRequirementService.patchRequirements(manualScenario,
            requirements));

    // Then: the other scenario's requirement is neither moved nor overwritten
    assertEquals(ErrorType.RESOURCE_ALREADY_EXISTS, exception.getErrorType());
    verify(tmsManualScenarioRequirementRepository, never()).findById(any());
    verify(tmsManualScenarioRequirementRepository, never()).saveAll(any());
  }

  @Test
  void shouldNotPatchRequirementsWhenListIsNull() {
    // When
    tmsManualScenarioRequirementService.patchRequirements(manualScenario, null);

    // Then
    verify(tmsManualScenarioRequirementRepository, never()).saveAll(any());
  }

  @Test
  void shouldDeleteAllRequirementsWhenPatchListIsEmpty() {
    var existingReq = createRequirementEntity("REQ-001", "Existing");
    existingReq.setNumber(0);
    manualScenario.setRequirements(new ArrayList<>(List.of(existingReq)));
    when(tmsManualScenarioRequirementRepository.findByManualScenarioIdOrderByNumberAsc(
        manualScenario.getId())).thenReturn(List.of(existingReq));

    // When
    tmsManualScenarioRequirementService.patchRequirements(manualScenario, Collections.emptyList());

    // Then
    verify(tmsManualScenarioRequirementRepository).deleteAll(List.of(existingReq));
    verify(tmsManualScenarioRequirementRepository, never()).saveAll(any());
    assertThat(manualScenario.getRequirements()).isEmpty();
  }

  @Test
  void shouldDeleteSavedRequirementsMissingFromPatchList() {
    var kept = createRequirementEntity("REQ-002", "Kept");
    kept.setNumber(1);
    var removed = createRequirementEntity("REQ-001", "Removed");
    removed.setNumber(0);
    manualScenario.setRequirements(new ArrayList<>(List.of(removed, kept)));
    when(tmsManualScenarioRequirementRepository.findByManualScenarioIdOrderByNumberAsc(
        manualScenario.getId())).thenReturn(List.of(removed, kept));
    when(tmsManualScenarioRequirementRepository.saveAll(anyList()))
        .thenAnswer(invocation -> invocation.getArgument(0));

    // When
    tmsManualScenarioRequirementService.patchRequirements(manualScenario,
        List.of(TmsRequirementRQ.builder().id("REQ-002").value("Updated").build()));

    // Then
    verify(tmsManualScenarioRequirementRepository).deleteAll(List.of(removed));
    verify(tmsManualScenarioRequirementRepository).saveAll(requirementsCaptor.capture());
    assertThat(requirementsCaptor.getValue()).containsExactly(kept);
    assertThat(kept.getValue()).isEqualTo("Updated");
    assertThat(manualScenario.getRequirements()).containsExactly(kept);
  }

  @Test
  void shouldNotTouchRequirementsWhenPatchListIsEmptyAndNothingSaved() {
    manualScenario.setRequirements(new ArrayList<>());

    // When
    tmsManualScenarioRequirementService.patchRequirements(manualScenario, Collections.emptyList());

    // Then
    verify(tmsManualScenarioRequirementRepository, never()).deleteAll(any());
    verify(tmsManualScenarioRequirementRepository, never()).saveAll(any());
    assertThat(manualScenario.getRequirements()).isEmpty();
  }

  // ===== DELETE =====

  @Test
  void shouldDeleteAllByTestCaseId() {
    // When
    tmsManualScenarioRequirementService.deleteAllByTestCaseId(123L);

    // Then
    verify(tmsManualScenarioRequirementRepository).deleteAllByTestCaseId(123L);
  }

  @Test
  void shouldNotDeleteWhenTestCaseIdIsNull() {
    // When
    tmsManualScenarioRequirementService.deleteAllByTestCaseId(null);

    // Then
    verify(tmsManualScenarioRequirementRepository, never()).deleteAllByTestCaseId(any());
  }

  @Test
  void shouldDeleteAllByTestCaseIds() {
    // Given
    var testCaseIds = List.of(1L, 2L, 3L);

    // When
    tmsManualScenarioRequirementService.deleteAllByTestCaseIds(testCaseIds);

    // Then
    verify(tmsManualScenarioRequirementRepository).deleteAllByTestCaseIds(testCaseIds);
  }

  @Test
  void shouldNotDeleteWhenTestCaseIdsIsEmpty() {
    // When
    tmsManualScenarioRequirementService.deleteAllByTestCaseIds(Collections.emptyList());

    // Then
    verify(tmsManualScenarioRequirementRepository, never()).deleteAllByTestCaseIds(any());
  }

  @Test
  void shouldNotDeleteWhenTestCaseIdsIsNull() {
    // When
    tmsManualScenarioRequirementService.deleteAllByTestCaseIds(null);

    // Then
    verify(tmsManualScenarioRequirementRepository, never()).deleteAllByTestCaseIds(any());
  }

  @Test
  void shouldDeleteAllByTestFolderId() {
    // When
    tmsManualScenarioRequirementService.deleteAllByTestFolderId(1L, 123L);

    // Then
    verify(tmsManualScenarioRequirementRepository).deleteAllByTestFolderId(1L, 123L);
  }

  @Test
  void shouldNotDeleteByTestFolderIdWhenProjectIdIsNull() {
    // When
    tmsManualScenarioRequirementService.deleteAllByTestFolderId(null, 123L);

    // Then
    verify(tmsManualScenarioRequirementRepository, never()).deleteAllByTestFolderId(any(), any());
  }

  @Test
  void shouldNotDeleteByTestFolderIdWhenFolderIdIsNull() {
    // When
    tmsManualScenarioRequirementService.deleteAllByTestFolderId(1L, null);

    // Then
    verify(tmsManualScenarioRequirementRepository, never()).deleteAllByTestFolderId(any(), any());
  }

  // ===== DUPLICATE =====

  @Test
  void shouldDuplicateRequirements() {
    // Given
    var originalScenario = createManualScenario();
    var duplicatedScenario = new TmsManualScenario();
    duplicatedScenario.setId(20L);

    var originalReq1 = createRequirementEntity("REQ-001", "Requirement 1");
    originalReq1.setManualScenario(originalScenario);
    originalReq1.setNumber(1);

    var originalReq2 = createRequirementEntity("REQ-002", "Requirement 2");
    originalReq2.setManualScenario(originalScenario);
    originalReq2.setNumber(0);

    originalScenario.setRequirements(List.of(originalReq1, originalReq2));

    var duplicatedReq1 = createRequirementEntity("REQ-001", "Requirement 1");
    var duplicatedReq2 = createRequirementEntity("REQ-002", "Requirement 2");

    when(tmsManualScenarioRequirementMapper.duplicate(originalReq2)).thenReturn(duplicatedReq2);
    when(tmsManualScenarioRequirementMapper.duplicate(originalReq1)).thenReturn(duplicatedReq1);

    // When
    tmsManualScenarioRequirementService.duplicateRequirements(originalScenario, duplicatedScenario);

    // Then
    verify(tmsManualScenarioRequirementMapper).duplicate(originalReq1);
    verify(tmsManualScenarioRequirementMapper).duplicate(originalReq2);
    verify(tmsManualScenarioRequirementRepository).saveAll(requirementsCaptor.capture());

    var savedRequirements = requirementsCaptor.getValue();
    assertThat(savedRequirements).hasSize(2);

    // Verify sorting by number (0 should come before 1)
    assertThat(savedRequirements.get(0)).isEqualTo(duplicatedReq2);
    assertThat(savedRequirements.get(1)).isEqualTo(duplicatedReq1);

    // Verify manual scenario assignment
    savedRequirements.forEach(req ->
        assertThat(req.getManualScenario()).isEqualTo(duplicatedScenario));

    // Copies get fresh ids (the id is the primary key)
    assertThat(savedRequirements).extracting(TmsManualScenarioRequirement::getId)
        .doesNotContain("REQ-001", "REQ-002")
        .doesNotHaveDuplicates();
    assertThat(savedRequirements).extracting(TmsManualScenarioRequirement::getValue)
        .containsExactly("Requirement 2", "Requirement 1");
  }

  @Test
  void shouldNotDuplicateRequirementsWhenOriginalHasNone() {
    // Given
    var originalScenario = createManualScenario();
    originalScenario.setRequirements(null);
    var duplicatedScenario = new TmsManualScenario();
    duplicatedScenario.setId(20L);

    // When
    tmsManualScenarioRequirementService.duplicateRequirements(originalScenario, duplicatedScenario);

    // Then
    verify(tmsManualScenarioRequirementRepository, never()).saveAll(any());
  }

  @Test
  void shouldNotDuplicateRequirementsWhenOriginalHasEmptySet() {
    // Given
    var originalScenario = createManualScenario();
    originalScenario.setRequirements(Collections.emptyList());
    var duplicatedScenario = new TmsManualScenario();
    duplicatedScenario.setId(20L);

    // When
    tmsManualScenarioRequirementService.duplicateRequirements(originalScenario, duplicatedScenario);

    // Then
    verify(tmsManualScenarioRequirementRepository, never()).saveAll(any());
  }

  // ===== SERVER-MINTED IDS =====

  private static final String UUID_REGEX =
      "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

  private void mockMapperToEntityWithoutId() {
    when(tmsManualScenarioRequirementMapper.toEntity(any(TmsRequirementRQ.class)))
        .thenAnswer(invocation -> {
          TmsRequirementRQ rq = invocation.getArgument(0);
          return createRequirementEntity(rq.getId(), rq.getValue());
        });
  }

  @Test
  void shouldMintUuidOnCreateWhenIdIsAbsentOrBlank() {
    var withNull = TmsRequirementRQ.builder().value("null id").build();
    var withEmpty = TmsRequirementRQ.builder().id("").value("empty id").build();
    var withBlank = TmsRequirementRQ.builder().id("   ").value("blank id").build();
    when(tmsManualScenarioRequirementRepository.findAllById(any()))
        .thenReturn(Collections.emptyList());
    mockMapperToEntityWithoutId();
    when(tmsManualScenarioRequirementRepository.saveAll(anyList()))
        .thenAnswer(invocation -> invocation.getArgument(0));

    tmsManualScenarioRequirementService.createRequirements(manualScenario,
        List.of(withNull, withEmpty, withBlank));

    verify(tmsManualScenarioRequirementRepository).findAllById(Collections.emptyList());
    verify(tmsManualScenarioRequirementRepository).saveAll(requirementsCaptor.capture());
    var saved = requirementsCaptor.getValue();
    assertThat(saved).hasSize(3);
    saved.forEach(r -> assertThat(r.getId()).matches(UUID_REGEX));
    assertThat(saved.stream().map(TmsManualScenarioRequirement::getId).distinct()).hasSize(3);
  }

  @Test
  void shouldKeepUnknownClientIdOnCreate() {
    var rq = TmsRequirementRQ.builder().id("client-id").value("v").build();
    when(tmsManualScenarioRequirementRepository.findAllById(any()))
        .thenReturn(Collections.emptyList());
    mockMapperToEntityWithoutId();
    when(tmsManualScenarioRequirementRepository.saveAll(anyList()))
        .thenAnswer(invocation -> invocation.getArgument(0));

    tmsManualScenarioRequirementService.createRequirements(manualScenario, List.of(rq));

    verify(tmsManualScenarioRequirementRepository).saveAll(requirementsCaptor.capture());
    assertThat(requirementsCaptor.getValue().get(0).getId()).isEqualTo("client-id");
  }

  @Test
  void shouldUpdateExistingAndMintNewOnCreateWithMixedList() {
    var existing = createRequirementEntity("REQ-001", "Old");
    existing.setManualScenario(manualScenario);
    existing.setNumber(7);
    var existingRQ = TmsRequirementRQ.builder().id("REQ-001").value("Updated").build();
    var newRQ = TmsRequirementRQ.builder().value("Brand new").build();
    when(tmsManualScenarioRequirementRepository.findAllById(List.of("REQ-001")))
        .thenReturn(List.of(existing));
    mockMapperToEntityWithoutId();
    when(tmsManualScenarioRequirementRepository.saveAll(anyList()))
        .thenAnswer(invocation -> invocation.getArgument(0));

    tmsManualScenarioRequirementService.createRequirements(manualScenario,
        List.of(existingRQ, newRQ));

    verify(tmsManualScenarioRequirementRepository).saveAll(requirementsCaptor.capture());
    var saved = requirementsCaptor.getValue();
    assertThat(saved).hasSize(2);
    assertThat(saved.get(0).getId()).isEqualTo("REQ-001");
    assertThat(saved.get(0).getValue()).isEqualTo("Updated");
    assertThat(saved.get(0).getNumber()).isEqualTo(0);
    assertThat(saved.get(1).getId()).matches(UUID_REGEX);
    assertThat(saved.get(1).getValue()).isEqualTo("Brand new");
    assertThat(saved.get(1).getNumber()).isEqualTo(1);
  }

  @Test
  void shouldMintUuidOnBatchCreateWhenIdIsAbsentOrBlank() {
    var secondScenario = createManualScenario();
    secondScenario.setId(2L);
    var absent = TmsRequirementRQ.builder().value("absent").build();
    var blank = TmsRequirementRQ.builder().id(" ").value("blank").build();
    mockMapperToEntityWithoutId();
    when(tmsManualScenarioRequirementRepository.saveAll(anyList()))
        .thenAnswer(invocation -> invocation.getArgument(0));

    tmsManualScenarioRequirementService.createRequirementsBatch(
        List.of(manualScenario, secondScenario), List.of(List.of(absent), List.of(blank)));

    verify(tmsManualScenarioRequirementRepository, never()).findAllById(any());
    verify(tmsManualScenarioRequirementRepository).saveAll(requirementsCaptor.capture());
    var saved = requirementsCaptor.getValue();
    assertThat(saved).hasSize(2);
    saved.forEach(r -> assertThat(r.getId()).matches(UUID_REGEX));
    assertThat(saved.get(0).getId()).isNotEqualTo(saved.get(1).getId());
  }

  @Test
  void shouldMintUuidOnPatchWhenIdIsAbsentOrBlankAndKeepNumbersSequential() {
    var existingReq = createRequirementEntity("REQ-001", "Existing");
    existingReq.setNumber(0);
    manualScenario.setRequirements(new ArrayList<>(List.of(existingReq)));
    var existingRQ = TmsRequirementRQ.builder().id("REQ-001").value("Updated").build();
    var absent = TmsRequirementRQ.builder().value("absent").build();
    var blank = TmsRequirementRQ.builder().id("").value("blank").build();
    when(tmsManualScenarioRequirementRepository.findByManualScenarioIdOrderByNumberAsc(
        manualScenario.getId())).thenReturn(List.of(existingReq));
    mockMapperToEntityWithoutId();
    when(tmsManualScenarioRequirementRepository.saveAll(anyList()))
        .thenAnswer(invocation -> invocation.getArgument(0));

    tmsManualScenarioRequirementService.patchRequirements(manualScenario,
        List.of(existingRQ, absent, blank));

    verify(tmsManualScenarioRequirementRepository, never()).existsById(any());
    verify(tmsManualScenarioRequirementRepository).saveAll(requirementsCaptor.capture());
    var saved = requirementsCaptor.getValue();
    assertThat(saved).hasSize(3);
    assertThat(saved.get(0).getId()).isEqualTo("REQ-001");
    assertThat(saved.get(0).getValue()).isEqualTo("Updated");
    assertThat(saved.get(1).getId()).matches(UUID_REGEX);
    assertThat(saved.get(1).getNumber()).isEqualTo(1);
    assertThat(saved.get(2).getId()).matches(UUID_REGEX);
    assertThat(saved.get(2).getNumber()).isEqualTo(2);
  }



  @Test
  void shouldNotListKeptRequirementTwiceOnPatchAndAppendOnlyNewOnes() {
    var kept = createRequirementEntity("REQ-001", "Old");
    kept.setNumber(0);
    manualScenario.setRequirements(new ArrayList<>(List.of(kept)));
    var keptRQ = TmsRequirementRQ.builder().id("REQ-001").value("Updated").build();
    var newRQ = TmsRequirementRQ.builder().id("REQ-NEW").value("New").build();
    var newEntity = createRequirementEntity("REQ-NEW", "New");
    when(tmsManualScenarioRequirementRepository.findByManualScenarioIdOrderByNumberAsc(
        manualScenario.getId())).thenReturn(List.of(kept));
    when(tmsManualScenarioRequirementRepository.existsById("REQ-NEW")).thenReturn(false);
    when(tmsManualScenarioRequirementMapper.toEntity(newRQ)).thenReturn(newEntity);
    when(tmsManualScenarioRequirementRepository.saveAll(anyList()))
        .thenAnswer(invocation -> invocation.getArgument(0));

    tmsManualScenarioRequirementService.patchRequirements(manualScenario, List.of(keptRQ, newRQ));

    assertThat(manualScenario.getRequirements())
        .extracting(TmsManualScenarioRequirement::getId)
        .containsExactly("REQ-001", "REQ-NEW");
    assertThat(manualScenario.getRequirements().get(0).getValue()).isEqualTo("Updated");
  }

  @Test
  void shouldPatchRequirementsWhenScenarioCollectionIsNull() {
    var newRQ = TmsRequirementRQ.builder().id("REQ-NEW").value("New").build();
    var newEntity = createRequirementEntity("REQ-NEW", "New");
    manualScenario.setRequirements(null);
    when(tmsManualScenarioRequirementRepository.findByManualScenarioIdOrderByNumberAsc(
        manualScenario.getId())).thenReturn(List.of());
    when(tmsManualScenarioRequirementRepository.existsById("REQ-NEW")).thenReturn(false);
    when(tmsManualScenarioRequirementMapper.toEntity(newRQ)).thenReturn(newEntity);
    when(tmsManualScenarioRequirementRepository.saveAll(anyList()))
        .thenAnswer(invocation -> invocation.getArgument(0));

    tmsManualScenarioRequirementService.patchRequirements(manualScenario, List.of(newRQ));

    assertThat(manualScenario.getRequirements()).containsExactly(newEntity);
  }

  @Test
  void shouldSetSavedRequirementsOnDuplicatedScenario() {
    var originalScenario = createManualScenario();
    var duplicatedScenario = new TmsManualScenario();
    duplicatedScenario.setId(20L);
    var original = createRequirementEntity("REQ-001", "Requirement 1");
    original.setNumber(0);
    originalScenario.setRequirements(List.of(original));
    when(tmsManualScenarioRequirementMapper.duplicate(original))
        .thenReturn(createRequirementEntity("REQ-001", "Requirement 1"));
    when(tmsManualScenarioRequirementRepository.saveAll(anyList()))
        .thenAnswer(invocation -> invocation.getArgument(0));

    tmsManualScenarioRequirementService.duplicateRequirements(originalScenario, duplicatedScenario);

    assertThat(duplicatedScenario.getRequirements()).hasSize(1);
    assertThat(duplicatedScenario.getRequirements().get(0).getValue()).isEqualTo("Requirement 1");
    assertThat(duplicatedScenario.getRequirements().get(0).getManualScenario())
        .isEqualTo(duplicatedScenario);
  }

  private TmsManualScenario createManualScenario() {
    var scenario = new TmsManualScenario();
    scenario.setId(1L);
    scenario.setExecutionEstimationTime(30);
    scenario.setType(
        com.epam.reportportal.base.infrastructure.persistence.entity.tms.enums.TmsManualScenarioType.TEXT);
    return scenario;
  }

  private TmsManualScenarioRequirement createRequirementEntity(String id, String value) {
    return TmsManualScenarioRequirement.builder()
        .id(id)
        .value(value)
        .build();
  }
}
