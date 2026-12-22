package com.epam.reportportal.base.core.tms.service;

import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.NOT_FOUND;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.events.domain.tms.TestCaseCreatedEvent;
import com.epam.reportportal.base.core.events.domain.tms.TestCaseImportedEvent;
import com.epam.reportportal.base.core.tms.dto.NewTestFolderRQ;
import com.epam.reportportal.base.core.tms.pipeline.TmsAutomationStateService;
import com.epam.reportportal.base.core.tms.dto.TmsManualScenarioType;
import com.epam.reportportal.base.core.tms.dto.TmsRequirementRQ;
import com.epam.reportportal.base.core.tms.dto.TmsStepsManualScenarioRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseAttributeImportRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseAttributeRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseGenerationMetadataRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseGenerationRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseImportParseResult;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseImportRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseInTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseMetricsRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseQualityScoreRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderRS;
import com.epam.reportportal.base.core.tms.dto.TmsTextManualScenarioRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDuplicateTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchPatchTestCaseAttributesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchPatchTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchPatchTestCasesRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchReorderTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationResultRS;
import com.epam.reportportal.base.core.tms.dto.batch.TmsBatchSelectionRQ;
import com.epam.reportportal.base.core.tms.dto.batch.TmsTestCaseIdsOrSelection;
import com.epam.reportportal.base.core.tms.mapper.TmsTestCaseActivityResourceMapper;
import com.epam.reportportal.base.core.tms.mapper.TmsTestCaseMapper;
import com.epam.reportportal.base.core.tms.mapper.exporter.TmsTestCaseExporter;
import com.epam.reportportal.base.core.tms.mapper.factory.TmsTestCaseExporterFactory;
import com.epam.reportportal.base.core.tms.mapper.factory.TmsTestCaseImporterFactory;
import com.epam.reportportal.base.core.tms.mapper.importer.TmsTestCaseImporter;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterCondition;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestPlanTestCaseRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.filterable.TmsTestCaseFilterableRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCase;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseExecution;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseVersion;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestFolder;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.enums.TmsTestCaseOrigin;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.enums.TmsTestCaseStatus;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.activity.TestCaseActivityResource;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class TmsTestCaseServiceImplTest {

  private static final List<Long> SELECTED_TEST_CASE_IDS = List.of(7L, 8L);

  private static final String TEST_FOLDER_NOT_FOUND_BY_ID =
      "Test Folder with id: %d for project: %d";

  @Mock
  private TmsTestCaseMapper tmsTestCaseMapper;

  @Mock
  private TmsTestCaseRepository tmsTestCaseRepository;

  @Mock
  private TmsTestCaseFilterableRepository tmsTestCaseFilterableRepository;

  @Mock
  private TmsTestCaseAttributeService tmsTestCaseAttributeService;

  @Mock
  private TmsTestCaseVersionService tmsTestCaseVersionService;

  @Mock
  private TmsTestFolderService tmsTestFolderService;

  @Mock
  private TmsTestCaseImporterFactory importerFactory;

  @Mock
  private TmsTestCaseExporterFactory exporterFactory;

  @Mock
  private TmsTestCaseImporter importer;

  @Mock
  private TmsTestCaseExporter exporter;

  @Mock
  private TmsTestPlanTestCaseRepository tmsTestPlanTestCaseRepository;

  @Mock
  private TmsTestCaseExecutionService tmsTestCaseExecutionService;

  @Mock
  private TmsManualLaunchService tmsManualLaunchService;

  @Mock
  private TmsAttributeService tmsAttributeService;

  @Mock
  private ApplicationEventPublisher eventPublisher;

  @Mock
  private TmsTestCaseActivityResourceMapper tmsTestCaseActivityResourceMapper;

  @Mock
  private TmsTestCaseSelectionResolver tmsTestCaseSelectionResolver;

  @Mock
  private TmsTestCaseQualityService tmsTestCaseQualityService;

  @Mock
  private TmsTestCaseReadyEligibilityService tmsTestCaseReadyEligibilityService;

  @Mock
  private TmsAutomationStateService tmsAutomationStateService;

  @Mock
  private TmsTestCaseLifecycleService tmsTestCaseLifecycleService;

  @Mock
  private HttpServletResponse response;

  @Mock
  private EntityManager entityManager;

  @InjectMocks
  private TmsTestCaseServiceImpl sut;

  private MembershipDetails membershipDetails;
  private ReportPortalUser user;

  private TmsTestCaseRQ testCaseRQ;
  private TmsTestCase testCase;
  private TmsTestCaseRS testCaseRS;
  private TmsTestCaseVersion testCaseVersion;
  private TmsTestCaseExecution testCaseExecution;
  private TmsTextManualScenarioRQ textManualScenarioRQ;
  private TmsStepsManualScenarioRQ stepsManualScenarioRQ;
  private NewTestFolderRQ newTestFolderRQ;
  private TmsTestFolderRS testFolderRS;
  private TmsTestFolder testFolder;
  private List<TmsTestCaseAttributeRQ> attributes;
  private long projectId;
  private Long testCaseId;
  private Long testFolderId;
  private Long testPlanId;
  private Long testCaseId1;
  private Long testCaseId2;
  private TmsTestCase testCase1;
  private TmsTestCase testCase2;
  private TmsTestCaseVersion version1;
  private TmsTestCaseVersion version2;
  private TmsTestCaseExecution execution1;
  private TmsTestCaseExecution execution2;
  private Launch launch1;
  private Launch launch2;
  private TmsTestCaseInTestPlanRS testCaseInPlanRS1;
  private TmsTestCaseInTestPlanRS testCaseInPlanRS2;
  private Pageable pageable;
  private Filter filter;

  @BeforeEach
  void setUp() {
    // nothing blocks a case from becoming Ready unless a test says so
    lenient().when(tmsTestCaseReadyEligibilityService.canBecomeReady(any())).thenReturn(true);
    projectId = 1L;
    testCaseId = 2L;
    testFolderId = 4L;

    membershipDetails = mock(MembershipDetails.class);
    user = mock(ReportPortalUser.class);
    lenient().when(membershipDetails.getProjectId()).thenReturn(projectId);
    lenient().when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(anyLong(), anyList()))
        .thenAnswer(invocation -> invocation.getArgument(1));
    // Without a selection the resolver returns the IDs of the request
    lenient().when(tmsTestCaseSelectionResolver.resolveForEdit(anyLong(), any()))
        .thenAnswer(invocation -> invocation.<TmsTestCaseIdsOrSelection>getArgument(1)
            .getTestCaseIds());
    lenient().when(tmsTestCaseSelectionResolver.resolveForDuplicate(anyLong(), any()))
        .thenAnswer(invocation -> invocation.<TmsTestCaseIdsOrSelection>getArgument(1)
            .getTestCaseIds());

    lenient().when(tmsTestCaseActivityResourceMapper.buildActivityResource(any(), any()))
        .thenReturn(mock(TestCaseActivityResource.class));
    lenient().when(tmsTestCaseActivityResourceMapper.buildTestCaseCreatedEvent(any(), any(), any()))
        .thenReturn(mock(TestCaseCreatedEvent.class));
    lenient().when(tmsTestCaseActivityResourceMapper.buildTestCaseImportedEvent(any(), any(), any()))
        .thenReturn(mock(com.epam.reportportal.base.core.events.domain.tms.TestCaseImportedEvent.class));

    attributes = new ArrayList<>();
    var attribute = new TmsTestCaseAttributeRQ();
    attribute.setId(3L);
    attributes.add(attribute);

    textManualScenarioRQ = TmsTextManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.TEXT)
        .executionEstimationTime(JsonNullable.of(30))
        .requirements(List.of(TmsRequirementRQ.builder()
            .id("REQ-1").value("http://requirements.com").build()))
        .instructions("Test instructions")
        .expectedResult("Expected result")
        .build();

    stepsManualScenarioRQ = TmsStepsManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.STEPS)
        .executionEstimationTime(JsonNullable.of(45))
        .requirements(List.of(TmsRequirementRQ.builder()
            .id("REQ-1").value("http://requirements.com").build()))
        .steps(Collections.emptyList())
        .build();

    newTestFolderRQ = new NewTestFolderRQ();
    newTestFolderRQ.setName("Test Folder");

    testFolderRS = new TmsTestFolderRS();
    testFolderRS.setId(testFolderId);

    testFolder = new TmsTestFolder();
    testFolder.setId(testFolderId);
    testFolder.setName("Test Folder");

    testCaseRQ = new TmsTestCaseRQ();
    testCaseRQ.setName("Test Case");
    testCaseRQ.setDescription("Description");
    testCaseRQ.setTestFolder(newTestFolderRQ);
    testCaseRQ.setAttributes(attributes);
    testCaseRQ.setManualScenario(textManualScenarioRQ);

    testCase = new TmsTestCase();
    testCase.setId(testCaseId);
    testCase.setName("Test Case");
    testCase.setDescription("Description");
    testCase.setTestFolder(testFolder);

    testCaseVersion = new TmsTestCaseVersion();
    testCaseVersion.setId(1L);
    testCaseVersion.setTestCase(testCase);

    testCaseExecution = new TmsTestCaseExecution();
    testCaseExecution.setId(1L);

    testCaseRS = new TmsTestCaseRS();
    testCaseRS.setId(testCaseId);
    testCaseRS.setName("Test Case");
    testCaseRS.setDescription("Description");

    testPlanId = 100L;
    testCaseId1 = 10L;
    testCaseId2 = 20L;
    pageable = PageRequest.of(0, 10);
    filter = mock(Filter.class);

    testCase1 = new TmsTestCase();
    testCase1.setId(testCaseId1);
    testCase1.setName("Test Case 1");

    testCase2 = new TmsTestCase();
    testCase2.setId(testCaseId2);
    testCase2.setName("Test Case 2");

    version1 = new TmsTestCaseVersion();
    version1.setId(1L);
    version1.setTestCase(testCase1);

    version2 = new TmsTestCaseVersion();
    version2.setId(2L);
    version2.setTestCase(testCase2);

    execution1 = new TmsTestCaseExecution();
    execution1.setId(101L);
    execution1.setTestCaseId(testCaseId1);
    execution1.setLaunchId(1001L);

    execution2 = new TmsTestCaseExecution();
    execution2.setId(102L);
    execution2.setTestCaseId(testCaseId2);
    execution2.setLaunchId(1002L);

    launch1 = new Launch();
    launch1.setId(1001L);
    launch1.setName("Launch 1");

    launch2 = new Launch();
    launch2.setId(1002L);
    launch2.setName("Launch 2");

    testCaseInPlanRS1 = TmsTestCaseInTestPlanRS.builder()
        .id(testCaseId1)
        .name("Test Case 1")
        .build();

    testCaseInPlanRS2 = TmsTestCaseInTestPlanRS.builder()
        .id(testCaseId2)
        .name("Test Case 2")
        .build();

    sut.setTmsTestFolderService(tmsTestFolderService);
    sut.setTmsTestCaseExecutionService(tmsTestCaseExecutionService);
    sut.setTmsManualLaunchService(tmsManualLaunchService);
    sut.setTmsAttributeService(tmsAttributeService);
  }

  @Test
  void getTestCaseByProjectId_ShouldReturnListOfTestCases() {
    var testCases = List.of(testCase);
    when(tmsTestCaseRepository.findByProjectId(projectId)).thenReturn(testCases);
    when(tmsTestCaseMapper.convert(testCase)).thenReturn(testCaseRS);

    var result = sut.getTestCaseByProjectId(projectId);

    assertNotNull(result);
    assertEquals(1, result.size());
    assertEquals(testCaseRS, result.get(0));
    verify(tmsTestCaseRepository).findByProjectId(projectId);
    verify(tmsTestCaseMapper).convert(testCase);
  }

  @Test
  void getById_WhenTestCaseExists_ShouldReturnTestCase() {
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));
    when(tmsTestCaseVersionService.getDefaultVersion(testCaseId)).thenReturn(testCaseVersion);
    when(tmsTestCaseExecutionService.getLastTestCaseExecution(testCaseId))
        .thenReturn(testCaseExecution);
    when(tmsTestCaseMapper.convert(testCase, testCaseVersion, testCaseExecution, null))
        .thenReturn(testCaseRS);

    var result = sut.getById(projectId, testCaseId);

    assertNotNull(result);
    assertEquals(testCaseRS, result);
    verify(tmsTestCaseRepository).findByProjectIdAndId(projectId, testCaseId);
    verify(tmsTestCaseVersionService).getDefaultVersion(testCaseId);
    verify(tmsTestCaseExecutionService).getLastTestCaseExecution(testCaseId);
    verify(tmsTestCaseMapper).convert(testCase, testCaseVersion, testCaseExecution, null);
  }

  @Test
  void getById_WithoutLastExecution_ShouldReturnTestCaseWithoutCallingExecutionService() {
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));
    when(tmsTestCaseVersionService.getDefaultVersion(testCaseId)).thenReturn(testCaseVersion);
    when(tmsTestCaseMapper.convert(testCase, testCaseVersion, null))
        .thenReturn(testCaseRS);

    var result = sut.getById(projectId, testCaseId, false);

    assertNotNull(result);
    assertEquals(testCaseRS, result);
    verify(tmsTestCaseRepository).findByProjectIdAndId(projectId, testCaseId);
    verify(tmsTestCaseVersionService).getDefaultVersion(testCaseId);
    verifyNoInteractions(tmsTestCaseExecutionService);
    verify(tmsTestCaseMapper).convert(testCase, testCaseVersion, null);
  }

  @Test
  void getByIdsMap_WithoutLastExecution_ShouldReturnMapWithoutCallingExecutionService() {
    var ids = List.of(testCaseId1, testCaseId2);
    when(tmsTestCaseRepository.findByProjectIdAndIds(projectId, ids))
        .thenReturn(List.of(testCase1, testCase2));
    when(tmsTestCaseVersionService.getDefaultVersions(ids))
        .thenReturn(Map.of(testCaseId1, version1, testCaseId2, version2));
    when(tmsTestCaseMapper.convert(testCase1, version1, null)).thenReturn(testCaseRS);
    var testCaseRS2 = new TmsTestCaseRS();
    testCaseRS2.setId(testCaseId2);
    when(tmsTestCaseMapper.convert(testCase2, version2, null)).thenReturn(testCaseRS2);

    var result = sut.getByIdsMap(projectId, ids, false);

    assertNotNull(result);
    assertEquals(2, result.size());
    assertEquals(testCaseRS, result.get(testCaseId1));
    assertEquals(testCaseRS2, result.get(testCaseId2));
    verify(tmsTestCaseRepository).findByProjectIdAndIds(projectId, ids);
    verify(tmsTestCaseVersionService).getDefaultVersions(ids);
    verifyNoInteractions(tmsTestCaseExecutionService);
  }

  @Test
  void getByIdsMap_WithDuplicateRepositoryResults_ShouldKeepOneResourcePerTestCase() {
    var ids = List.of(testCaseId1);
    when(tmsTestCaseRepository.findByProjectIdAndIds(projectId, ids))
        .thenReturn(List.of(testCase1, testCase1));
    when(tmsTestCaseVersionService.getDefaultVersions(ids))
        .thenReturn(Map.of(testCaseId1, version1));
    when(tmsTestCaseMapper.convert(testCase1, version1, null)).thenReturn(testCaseRS);

    var result = sut.getByIdsMap(projectId, ids, false);

    assertEquals(Map.of(testCaseId1, testCaseRS), result);
    verifyNoInteractions(tmsTestCaseExecutionService);
  }

  @Test
  void getByIdsMap_WithEmptyIds_ShouldReturnEmptyMap() {
    var result = sut.getByIdsMap(projectId, Collections.emptyList(), false);

    assertNotNull(result);
    assertTrue(result.isEmpty());
    verifyNoInteractions(tmsTestCaseRepository);
    verifyNoInteractions(tmsTestCaseVersionService);
    verifyNoInteractions(tmsTestCaseExecutionService);
  }

  @Test
  void getById_WhenTestCaseDoesNotExist_ShouldThrowNotFoundException() {
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.empty());

    assertThrows(ReportPortalException.class, () -> sut.getById(projectId, testCaseId));
    verify(tmsTestCaseRepository).findByProjectIdAndId(projectId, testCaseId);
  }

  @Test
  void getById_WhenTestCaseDoesNotExistInProject_ShouldNotLeakDefaultVersionLookup() {
    // The project-scoped lookup must fail before the (project-unscoped) default-version lookup
    // ever runs, otherwise a foreign id's error would differ depending on whether it happens to
    // have a default version - an oracle for probing ids across projects.
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.empty());

    assertThrows(ReportPortalException.class, () -> sut.getById(projectId, testCaseId));
    verify(tmsTestCaseVersionService, never()).getDefaultVersion(any());
  }

  @Test
  void applyGeneration_WhenTestCaseNotFound_ShouldThrowNotFound() {
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.empty());
    var rq = TmsTestCaseGenerationRQ.builder().build();

    assertThrows(ReportPortalException.class, () -> sut.applyGeneration(projectId, testCaseId, rq));
    verify(tmsTestCaseVersionService, never()).getDefaultVersion(any());
  }

  @Test
  void applyGeneration_OnManualCaseWithAiSignal_ShouldRatchetOriginToAiAndDefaultStatusDraft() {
    var qualityScores = List.of(TmsTestCaseQualityScoreRQ.builder().criterionId(11L).score(20).build());
    var rq = TmsTestCaseGenerationRQ.builder().qualityScores(qualityScores).build();

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));
    when(tmsTestCaseVersionService.getDefaultVersion(testCaseId)).thenReturn(testCaseVersion);
    when(tmsTestCaseQualityService.hasAiSignal(qualityScores, null)).thenReturn(true);
    when(tmsTestCaseExecutionService.getLastTestCaseExecution(testCaseId))
        .thenReturn(testCaseExecution);
    when(tmsTestCaseMapper.convert(testCase, testCaseVersion, testCaseExecution, null))
        .thenReturn(testCaseRS);

    var result = sut.applyGeneration(projectId, testCaseId, rq);

    assertEquals(testCaseRS, result);
    assertEquals(TmsTestCaseOrigin.AI, testCase.getOrigin());
    assertEquals(TmsTestCaseStatus.DRAFT, testCase.getStatus());
    verify(tmsTestCaseQualityService).applyQualityScores(projectId, testCaseVersion, qualityScores);
    verify(tmsTestCaseQualityService).applyGenerationMetadata(testCaseVersion, null);
    verify(tmsTestCaseRepository).save(testCase);
  }

  @Test
  void applyGeneration_OnAlreadyAiCase_ShouldLeaveOriginAndStatusUnchanged() {
    testCase.setOrigin(TmsTestCaseOrigin.AI);
    testCase.setStatus(TmsTestCaseStatus.READY);
    var rq = TmsTestCaseGenerationRQ.builder()
        .generation(TmsTestCaseGenerationMetadataRQ.builder().model("claude-opus-5").build())
        .build();

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));
    when(tmsTestCaseVersionService.getDefaultVersion(testCaseId)).thenReturn(testCaseVersion);
    when(tmsTestCaseExecutionService.getLastTestCaseExecution(testCaseId))
        .thenReturn(testCaseExecution);
    when(tmsTestCaseMapper.convert(testCase, testCaseVersion, testCaseExecution, null))
        .thenReturn(testCaseRS);

    sut.applyGeneration(projectId, testCaseId, rq);

    assertEquals(TmsTestCaseOrigin.AI, testCase.getOrigin());
    assertEquals(TmsTestCaseStatus.READY, testCase.getStatus());
    verify(tmsTestCaseRepository, never()).save(any());
  }

  @Test
  void applyGeneration_WithoutAiSignal_ShouldLeaveOriginManualAndStillApplyWrites() {
    var rq = TmsTestCaseGenerationRQ.builder().build();

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));
    when(tmsTestCaseVersionService.getDefaultVersion(testCaseId)).thenReturn(testCaseVersion);
    when(tmsTestCaseExecutionService.getLastTestCaseExecution(testCaseId))
        .thenReturn(testCaseExecution);
    when(tmsTestCaseMapper.convert(testCase, testCaseVersion, testCaseExecution, null))
        .thenReturn(testCaseRS);

    sut.applyGeneration(projectId, testCaseId, rq);

    assertEquals(TmsTestCaseOrigin.MANUAL, testCase.getOrigin());
    assertEquals(TmsTestCaseStatus.READY, testCase.getStatus());
    verify(tmsTestCaseQualityService).applyQualityScores(projectId, testCaseVersion, null);
    verify(tmsTestCaseQualityService).applyGenerationMetadata(testCaseVersion, null);
    verify(tmsTestCaseRepository, never()).save(any());
  }

  @Test
  void create_WithTestFolder_ShouldCreateAndReturnTestCase() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);

    when(tmsTestFolderService.create(eq(projectId), any(NewTestFolderRQ.class)))
        .thenReturn(testFolderRS);
    when(tmsTestCaseMapper.convertFromRQ(projectId, testCaseRQ, testFolderId))
        .thenReturn(testCase);
    when(tmsTestCaseVersionService.createDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ)).thenReturn(testCaseVersion);
    when(tmsTestCaseMapper.convert(testCase, testCaseVersion, null)).thenReturn(testCaseRS);

    var result = sut.create(membershipDetails, user, testCaseRQ);

    assertNotNull(result);
    assertEquals(testCaseRS, result);
    verify(tmsTestFolderService).create(eq(projectId), any(NewTestFolderRQ.class));
    verify(tmsTestCaseMapper).convertFromRQ(projectId, testCaseRQ, testFolderId);
    verify(tmsTestCaseRepository).save(testCase);
    verify(tmsTestCaseAttributeService).createTestCaseAttributes(projectId, testCase, attributes);
    verify(tmsTestCaseVersionService).createDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ);
    verify(tmsTestCaseMapper).convert(testCase, testCaseVersion, null);
  }

  @Test
  void create_WithTestFolderId_ShouldCreateAndReturnTestCase() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);

    var testCaseWithFolderIdRQ = new TmsTestCaseRQ();
    testCaseWithFolderIdRQ.setName("Test Case");
    testCaseWithFolderIdRQ.setDescription("Description");
    testCaseWithFolderIdRQ.setTestFolderId(testFolderId);
    testCaseWithFolderIdRQ.setAttributes(attributes);
    testCaseWithFolderIdRQ.setManualScenario(textManualScenarioRQ);

    when(tmsTestFolderService.existsById(projectId, testFolderId)).thenReturn(true);
    when(tmsTestCaseMapper.convertFromRQ(projectId, testCaseWithFolderIdRQ, testFolderId))
        .thenReturn(testCase);
    when(tmsTestCaseVersionService.createDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ)).thenReturn(testCaseVersion);
    when(tmsTestCaseMapper.convert(testCase, testCaseVersion, null)).thenReturn(testCaseRS);

    var result = sut.create(membershipDetails, user, testCaseWithFolderIdRQ);

    assertNotNull(result);
    assertEquals(testCaseRS, result);
    verify(tmsTestFolderService).existsById(projectId, testFolderId);
    verify(tmsTestCaseMapper).convertFromRQ(projectId, testCaseWithFolderIdRQ, testFolderId);
    verify(tmsTestCaseRepository).save(testCase);
    verify(tmsTestCaseAttributeService).createTestCaseAttributes(projectId, testCase, attributes);
    verify(tmsTestCaseVersionService).createDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ);
    verify(tmsTestCaseMapper).convert(testCase, testCaseVersion, null);
  }

  @Test
  void create_WithoutExplicitStatus_ShouldDefaultToReady() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);
    when(tmsTestFolderService.create(eq(projectId), any(NewTestFolderRQ.class)))
        .thenReturn(testFolderRS);
    when(tmsTestCaseMapper.convertFromRQ(projectId, testCaseRQ, testFolderId))
        .thenReturn(testCase);
    when(tmsTestCaseVersionService.createDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ)).thenReturn(testCaseVersion);
    when(tmsTestCaseMapper.convert(testCase, testCaseVersion, null)).thenReturn(testCaseRS);

    sut.create(membershipDetails, user, testCaseRQ);

    assertEquals(TmsTestCaseStatus.READY, testCase.getStatus());
  }

  @Test
  void create_WithExplicitStatus_ShouldHonorExplicitStatus() {
    // A manual create still lets the caller override the READY default explicitly, e.g. to
    // create a manual draft.
    testCaseRQ.setStatus(com.epam.reportportal.base.core.tms.dto.TmsTestCaseStatus.DRAFT);
    when(membershipDetails.getProjectId()).thenReturn(projectId);
    when(tmsTestFolderService.create(eq(projectId), any(NewTestFolderRQ.class)))
        .thenReturn(testFolderRS);
    when(tmsTestCaseMapper.convertFromRQ(projectId, testCaseRQ, testFolderId))
        .thenReturn(testCase);
    when(tmsTestCaseVersionService.createDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ)).thenReturn(testCaseVersion);
    when(tmsTestCaseMapper.convert(testCase, testCaseVersion, null)).thenReturn(testCaseRS);

    sut.create(membershipDetails, user, testCaseRQ);

    assertEquals(TmsTestCaseOrigin.MANUAL, testCase.getOrigin());
    assertEquals(TmsTestCaseStatus.DRAFT, testCase.getStatus());
  }

  @Test
  void create_WithStepsManualScenario_ShouldCreateAndReturnTestCase() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);

    var testCaseWithStepsRQ = new TmsTestCaseRQ();
    testCaseWithStepsRQ.setName("Test Case");
    testCaseWithStepsRQ.setDescription("Description");
    testCaseWithStepsRQ.setTestFolder(newTestFolderRQ);
    testCaseWithStepsRQ.setAttributes(attributes);
    testCaseWithStepsRQ.setManualScenario(stepsManualScenarioRQ);

    when(tmsTestFolderService.create(eq(projectId), any(NewTestFolderRQ.class)))
        .thenReturn(testFolderRS);
    when(tmsTestCaseMapper.convertFromRQ(projectId, testCaseWithStepsRQ, testFolderId))
        .thenReturn(testCase);
    when(tmsTestCaseVersionService.createDefaultTestCaseVersion(
        projectId, testCase, stepsManualScenarioRQ)).thenReturn(testCaseVersion);
    when(tmsTestCaseMapper.convert(testCase, testCaseVersion, null)).thenReturn(testCaseRS);

    var result = sut.create(membershipDetails, user, testCaseWithStepsRQ);

    assertNotNull(result);
    assertEquals(testCaseRS, result);
    verify(tmsTestFolderService).create(eq(projectId), any(NewTestFolderRQ.class));
    verify(tmsTestCaseMapper).convertFromRQ(projectId, testCaseWithStepsRQ, testFolderId);
    verify(tmsTestCaseRepository).save(testCase);
    verify(tmsTestCaseAttributeService).createTestCaseAttributes(projectId, testCase, attributes);
    verify(tmsTestCaseVersionService).createDefaultTestCaseVersion(
        projectId, testCase, stepsManualScenarioRQ);
    verify(tmsTestCaseMapper).convert(testCase, testCaseVersion, null);
  }

  @Test
  void create_WithNewTestFolder_ShouldCreateFolderAndTestCase() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);

    var testFolderName = "New Folder";
    var newTestFolderRQ = new NewTestFolderRQ();
    newTestFolderRQ.setName(testFolderName);

    var testCaseRQWithNewFolder = new TmsTestCaseRQ();
    testCaseRQWithNewFolder.setName("Test Case");
    testCaseRQWithNewFolder.setTestFolder(newTestFolderRQ);
    testCaseRQWithNewFolder.setAttributes(attributes);
    testCaseRQWithNewFolder.setManualScenario(textManualScenarioRQ);

    var newFolderId = 10L;
    var newFolderRS = new TmsTestFolderRS();
    newFolderRS.setId(newFolderId);

    when(tmsTestFolderService.create(eq(projectId), any(NewTestFolderRQ.class)))
        .thenReturn(newFolderRS);
    when(tmsTestCaseMapper.convertFromRQ(projectId, testCaseRQWithNewFolder, newFolderId))
        .thenReturn(testCase);
    when(tmsTestCaseVersionService.createDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ)).thenReturn(testCaseVersion);
    when(tmsTestCaseMapper.convert(testCase, testCaseVersion, null)).thenReturn(testCaseRS);

    var result = sut.create(membershipDetails, user, testCaseRQWithNewFolder);

    assertNotNull(result);
    verify(tmsTestFolderService).create(eq(projectId), any(NewTestFolderRQ.class));
    verify(tmsTestCaseMapper).convertFromRQ(projectId, testCaseRQWithNewFolder, newFolderId);
    verify(tmsTestCaseVersionService).createDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ);
    verify(tmsTestCaseMapper).convert(testCase, testCaseVersion, null);
  }

  @Test
  void create_WithNonExistentTestFolderId_ShouldThrowReportPortalException() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);

    var testCaseWithFolderIdRQ = new TmsTestCaseRQ();
    testCaseWithFolderIdRQ.setName("Test Case");
    testCaseWithFolderIdRQ.setDescription("Description");
    testCaseWithFolderIdRQ.setTestFolderId(testFolderId);

    when(tmsTestFolderService.existsById(projectId, testFolderId)).thenReturn(false);

    assertThrows(ReportPortalException.class,
        () -> sut.create(membershipDetails, user, testCaseWithFolderIdRQ));
    verify(tmsTestFolderService).existsById(projectId, testFolderId);
    verify(tmsTestCaseRepository, never()).save(any());
  }

  @Test
  void create_WithoutTags_ShouldNotCreateAttributes() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);

    var testCaseRQWithoutTags = new TmsTestCaseRQ();
    testCaseRQWithoutTags.setName("Test Case");
    testCaseRQWithoutTags.setTestFolder(newTestFolderRQ);
    testCaseRQWithoutTags.setManualScenario(textManualScenarioRQ);

    when(tmsTestFolderService.create(eq(projectId), any(NewTestFolderRQ.class)))
        .thenReturn(testFolderRS);
    when(tmsTestCaseMapper.convertFromRQ(projectId, testCaseRQWithoutTags, testFolderId))
        .thenReturn(testCase);
    when(tmsTestCaseVersionService.createDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ)).thenReturn(testCaseVersion);
    when(tmsTestCaseMapper.convert(testCase, testCaseVersion, null)).thenReturn(testCaseRS);

    var result = sut.create(membershipDetails, user, testCaseRQWithoutTags);

    assertNotNull(result);
    verify(tmsTestCaseRepository).save(testCase);
    verify(tmsTestCaseAttributeService, never())
        .createTestCaseAttributes(eq(projectId), any(), any());
    verify(tmsTestCaseVersionService).createDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ);
    verify(tmsTestCaseMapper).convert(testCase, testCaseVersion, null);
  }

  @Test
  void update_WhenTestCaseExists_ShouldUpdateAndReturnTestCase() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);

    var convertedTestCase = new TmsTestCase();
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));
    when(tmsTestFolderService.create(eq(projectId), any(NewTestFolderRQ.class)))
        .thenReturn(testFolderRS);
    when(tmsTestCaseMapper.convertFromRQ(projectId, testCaseRQ, testFolderId))
        .thenReturn(convertedTestCase);
    when(tmsTestCaseVersionService.updateDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ)).thenReturn(testCaseVersion);
    when(tmsTestCaseExecutionService.getLastTestCaseExecution(testCaseId))
        .thenReturn(testCaseExecution);
    when(tmsTestCaseMapper.convert(testCase, testCaseVersion, testCaseExecution, null))
        .thenReturn(testCaseRS);

    var result = sut.update(membershipDetails, user, testCaseId, testCaseRQ);

    assertNotNull(result);
    assertEquals(testCaseRS, result);
    verify(tmsTestCaseRepository).findByProjectIdAndId(projectId, testCaseId);
    verify(tmsTestFolderService).create(eq(projectId), any(NewTestFolderRQ.class));
    verify(tmsTestCaseMapper).convertFromRQ(projectId, testCaseRQ, testFolderId);
    verify(tmsTestCaseMapper).update(testCase, convertedTestCase);
    verify(tmsTestCaseAttributeService).updateTestCaseAttributes(projectId, testCase, attributes);
    verify(tmsTestCaseVersionService).updateDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ);
    verify(tmsTestCaseExecutionService).getLastTestCaseExecution(testCaseId);
    verify(tmsTestCaseMapper).convert(testCase, testCaseVersion, testCaseExecution, null);
  }

  @Test
  void update_WhenTestCaseDoesNotExist_ShouldCreateNewTestCase() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.empty());
    when(tmsTestFolderService.create(eq(projectId), any(NewTestFolderRQ.class)))
        .thenReturn(testFolderRS);
    when(tmsTestCaseMapper.convertFromRQ(projectId, testCaseRQ, testFolderId))
        .thenReturn(testCase);
    when(tmsTestCaseVersionService.createDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ)).thenReturn(testCaseVersion);
    when(tmsTestCaseMapper.convert(testCase, testCaseVersion, null)).thenReturn(testCaseRS);

    var result = sut.update(membershipDetails, user, testCaseId, testCaseRQ);

    assertNotNull(result);
    assertEquals(testCaseRS, result);
    verify(tmsTestCaseRepository).findByProjectIdAndId(projectId, testCaseId);
    verify(tmsTestFolderService).create(eq(projectId), any(NewTestFolderRQ.class));
    verify(tmsTestCaseMapper).convertFromRQ(projectId, testCaseRQ, testFolderId);
    verify(tmsTestCaseRepository).save(testCase);
    verify(tmsTestCaseAttributeService).createTestCaseAttributes(projectId, testCase, attributes);
    verify(tmsTestCaseVersionService).createDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ);
    verify(tmsTestCaseMapper).convert(testCase, testCaseVersion, null);
  }

  @Test
  void update_WithTestFolderId_ShouldUpdateAndReturnTestCase() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);

    var testCaseWithFolderIdRQ = new TmsTestCaseRQ();
    testCaseWithFolderIdRQ.setName("Test Case");
    testCaseWithFolderIdRQ.setDescription("Description");
    testCaseWithFolderIdRQ.setTestFolderId(testFolderId);
    testCaseWithFolderIdRQ.setAttributes(attributes);
    testCaseWithFolderIdRQ.setManualScenario(textManualScenarioRQ);

    var convertedTestCase = new TmsTestCase();
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));
    when(tmsTestFolderService.existsById(projectId, testFolderId)).thenReturn(true);
    when(tmsTestCaseMapper.convertFromRQ(projectId, testCaseWithFolderIdRQ, testFolderId))
        .thenReturn(convertedTestCase);
    when(tmsTestCaseVersionService.updateDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ)).thenReturn(testCaseVersion);
    when(tmsTestCaseExecutionService.getLastTestCaseExecution(testCaseId))
        .thenReturn(testCaseExecution);
    when(tmsTestCaseMapper.convert(testCase, testCaseVersion, testCaseExecution, null))
        .thenReturn(testCaseRS);

    var result = sut.update(membershipDetails, user, testCaseId, testCaseWithFolderIdRQ);

    assertNotNull(result);
    assertEquals(testCaseRS, result);
    verify(tmsTestCaseRepository).findByProjectIdAndId(projectId, testCaseId);
    verify(tmsTestFolderService).existsById(projectId, testFolderId);
    verify(tmsTestCaseMapper).convertFromRQ(projectId, testCaseWithFolderIdRQ, testFolderId);
    verify(tmsTestCaseMapper).update(testCase, convertedTestCase);
    verify(tmsTestCaseAttributeService).updateTestCaseAttributes(projectId, testCase, attributes);
    verify(tmsTestCaseVersionService).updateDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ);
    verify(tmsTestCaseExecutionService).getLastTestCaseExecution(testCaseId);
    verify(tmsTestCaseMapper).convert(testCase, testCaseVersion, testCaseExecution, null);
  }

  @Test
  void update_WithNonExistentTestFolderId_ShouldThrowReportPortalException() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);

    var testCaseWithFolderIdRQ = new TmsTestCaseRQ();
    testCaseWithFolderIdRQ.setName("Test Case");
    testCaseWithFolderIdRQ.setDescription("Description");
    testCaseWithFolderIdRQ.setTestFolderId(testFolderId);

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));
    when(tmsTestFolderService.existsById(projectId, testFolderId)).thenReturn(false);

    assertThrows(ReportPortalException.class,
        () -> sut.update(membershipDetails, user, testCaseId, testCaseWithFolderIdRQ));
    verify(tmsTestCaseRepository).findByProjectIdAndId(projectId, testCaseId);
    verify(tmsTestFolderService).existsById(projectId, testFolderId);
    verify(tmsTestCaseMapper, never()).update(any(), any());
  }

  @Test
  void patch_WhenTestCaseExists_ShouldPatchAndReturnTestCase() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);

    var convertedTestCase = new TmsTestCase();
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));
    when(tmsTestFolderService.create(eq(projectId), any(NewTestFolderRQ.class)))
        .thenReturn(testFolderRS);
    when(tmsTestCaseMapper.convertFromPatchRQ(projectId, testCaseRQ, testFolderId))
        .thenReturn(convertedTestCase);
    when(tmsTestCaseVersionService.patchDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ)).thenReturn(testCaseVersion);
    when(tmsTestCaseExecutionService.getLastTestCaseExecution(testCaseId))
        .thenReturn(testCaseExecution);
    when(tmsTestCaseMapper.convert(testCase, testCaseVersion, testCaseExecution, null))
        .thenReturn(testCaseRS);

    var result = sut.patch(membershipDetails, user, testCaseId, testCaseRQ);

    assertNotNull(result);
    assertEquals(testCaseRS, result);
    verify(tmsTestCaseRepository).findByProjectIdAndId(projectId, testCaseId);
    verify(tmsTestFolderService).create(eq(projectId), any(NewTestFolderRQ.class));
    verify(tmsTestCaseMapper).convertFromPatchRQ(projectId, testCaseRQ, testFolderId);
    verify(tmsTestCaseMapper).patch(testCase, convertedTestCase);
    verify(tmsTestCaseAttributeService).patchTestCaseAttributes(projectId, testCase, attributes);
    verify(tmsTestCaseVersionService).patchDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ);
    verify(tmsTestCaseExecutionService).getLastTestCaseExecution(testCaseId);
    verify(tmsTestCaseMapper).convert(testCase, testCaseVersion, testCaseExecution, null);
  }

  @Test
  void patch_ShouldNeverTouchOriginOrStatus() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);

    var convertedTestCase = new TmsTestCase();
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));
    when(tmsTestFolderService.create(eq(projectId), any(NewTestFolderRQ.class)))
        .thenReturn(testFolderRS);
    when(tmsTestCaseMapper.convertFromPatchRQ(projectId, testCaseRQ, testFolderId))
        .thenReturn(convertedTestCase);
    when(tmsTestCaseVersionService.patchDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ)).thenReturn(testCaseVersion);
    when(tmsTestCaseExecutionService.getLastTestCaseExecution(testCaseId))
        .thenReturn(testCaseExecution);
    when(tmsTestCaseMapper.convert(testCase, testCaseVersion, testCaseExecution, null))
        .thenReturn(testCaseRS);

    sut.patch(membershipDetails, user, testCaseId, testCaseRQ);

    assertEquals(TmsTestCaseOrigin.MANUAL, testCase.getOrigin());
    assertEquals(TmsTestCaseStatus.READY, testCase.getStatus());
  }

  @Test
  void patch_OnAlreadyAiCase_ShouldLeaveOriginAndStatusUnchanged() {
    testCase.setOrigin(TmsTestCaseOrigin.AI);
    testCase.setStatus(TmsTestCaseStatus.READY);
    when(membershipDetails.getProjectId()).thenReturn(projectId);

    var convertedTestCase = new TmsTestCase();
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));
    when(tmsTestFolderService.create(eq(projectId), any(NewTestFolderRQ.class)))
        .thenReturn(testFolderRS);
    when(tmsTestCaseMapper.convertFromPatchRQ(projectId, testCaseRQ, testFolderId))
        .thenReturn(convertedTestCase);
    when(tmsTestCaseVersionService.patchDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ)).thenReturn(testCaseVersion);
    when(tmsTestCaseExecutionService.getLastTestCaseExecution(testCaseId))
        .thenReturn(testCaseExecution);
    when(tmsTestCaseMapper.convert(testCase, testCaseVersion, testCaseExecution, null))
        .thenReturn(testCaseRS);

    sut.patch(membershipDetails, user, testCaseId, testCaseRQ);

    assertEquals(TmsTestCaseOrigin.AI, testCase.getOrigin());
    assertEquals(TmsTestCaseStatus.READY, testCase.getStatus());
  }

  @Test
  void patch_WithTestFolderId_ShouldPatchAndReturnTestCase() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);

    var testCaseWithFolderIdRQ = new TmsTestCaseRQ();
    testCaseWithFolderIdRQ.setName("Test Case");
    testCaseWithFolderIdRQ.setDescription("Description");
    testCaseWithFolderIdRQ.setTestFolderId(testFolderId);
    testCaseWithFolderIdRQ.setAttributes(attributes);
    testCaseWithFolderIdRQ.setManualScenario(textManualScenarioRQ);

    var convertedTestCase = new TmsTestCase();
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));
    when(tmsTestFolderService.existsById(projectId, testFolderId)).thenReturn(true);
    when(tmsTestCaseMapper.convertFromPatchRQ(projectId, testCaseWithFolderIdRQ, testFolderId))
        .thenReturn(convertedTestCase);
    when(tmsTestCaseVersionService.patchDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ)).thenReturn(testCaseVersion);
    when(tmsTestCaseExecutionService.getLastTestCaseExecution(testCaseId))
        .thenReturn(testCaseExecution);
    when(tmsTestCaseMapper.convert(testCase, testCaseVersion, testCaseExecution, null))
        .thenReturn(testCaseRS);

    var result = sut.patch(membershipDetails, user, testCaseId, testCaseWithFolderIdRQ);

    assertNotNull(result);
    assertEquals(testCaseRS, result);
    verify(tmsTestCaseRepository).findByProjectIdAndId(projectId, testCaseId);
    verify(tmsTestFolderService).existsById(projectId, testFolderId);
    verify(tmsTestCaseMapper).convertFromPatchRQ(projectId, testCaseWithFolderIdRQ, testFolderId);
    verify(tmsTestCaseMapper).patch(testCase, convertedTestCase);
    verify(tmsTestCaseAttributeService).patchTestCaseAttributes(projectId, testCase, attributes);
    verify(tmsTestCaseVersionService).patchDefaultTestCaseVersion(
        projectId, testCase, textManualScenarioRQ);
    verify(tmsTestCaseExecutionService).getLastTestCaseExecution(testCaseId);
    verify(tmsTestCaseMapper).convert(testCase, testCaseVersion, testCaseExecution, null);
  }

  @Test
  void patch_WhenTestCaseDoesNotExist_ShouldThrowNotFoundException() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.empty());

    assertThrows(ReportPortalException.class,
        () -> sut.patch(membershipDetails, user, testCaseId, testCaseRQ));
    verify(tmsTestCaseRepository).findByProjectIdAndId(projectId, testCaseId);
  }

  @Test
  void patch_WithNonExistentTestFolderId_ShouldThrowReportPortalException() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);

    var testCaseWithFolderIdRQ = new TmsTestCaseRQ();
    testCaseWithFolderIdRQ.setName("Test Case");
    testCaseWithFolderIdRQ.setDescription("Description");
    testCaseWithFolderIdRQ.setTestFolderId(testFolderId);

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));
    when(tmsTestFolderService.existsById(projectId, testFolderId)).thenReturn(false);

    assertThrows(ReportPortalException.class,
        () -> sut.patch(membershipDetails, user, testCaseId, testCaseWithFolderIdRQ));
    verify(tmsTestCaseRepository).findByProjectIdAndId(projectId, testCaseId);
    verify(tmsTestFolderService).existsById(projectId, testFolderId);
    verify(tmsTestCaseMapper, never()).patch(any(), any());
  }

  @Test
  void delete_ShouldDeleteTestCase() {
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));

    sut.delete(membershipDetails, user, testCaseId);

    verify(tmsTestCaseRepository).findByProjectIdAndId(projectId, testCaseId);
    verify(tmsTestCaseAttributeService).deleteAllByTestCaseId(testCaseId);
    verify(tmsTestCaseVersionService).deleteAllByTestCaseId(testCaseId);
    verify(tmsTestPlanTestCaseRepository).deleteAllByTestCaseId(testCaseId);
    verify(tmsTestCaseRepository).delete(any(TmsTestCase.class));
  }

  @Test
  void delete_WhenTestCaseIsOutsideProject_ShouldNotDelete() {
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.empty());

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.delete(membershipDetails, user, testCaseId));
    assertEquals(NOT_FOUND, exception.getErrorType());

    verify(tmsTestCaseAttributeService, never()).deleteAllByTestCaseId(any());
    verify(tmsTestCaseVersionService, never()).deleteAllByTestCaseId(any());
    verify(tmsTestPlanTestCaseRepository, never()).deleteAllByTestCaseId(any());
    verify(tmsTestCaseRepository, never()).deleteById(any());
  }

  @Test
  void delete_WithBatchDeleteRequest_ShouldDeleteAllTestCases() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);

    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var deleteRequest = BatchDeleteTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .build();

    sut.delete(membershipDetails, user, deleteRequest);

    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
    verify(tmsTestCaseAttributeService).deleteAllByTestCaseIds(testCaseIds);
    verify(tmsTestCaseVersionService).deleteAllByTestCaseIds(testCaseIds);
    verify(tmsTestPlanTestCaseRepository).deleteAllByTestCaseIds(testCaseIds);
    verify(tmsTestCaseRepository).deleteAllByTestCaseIds(projectId, testCaseIds);
  }

  @Test
  void delete_WithSingleTestCaseId_ShouldDeleteTestCase() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);

    var singleTestCaseId = List.of(1L);
    var deleteRequest = BatchDeleteTestCasesRQ.builder()
        .testCaseIds(singleTestCaseId)
        .build();

    sut.delete(membershipDetails, user, deleteRequest);

    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, singleTestCaseId);
    verify(tmsTestCaseAttributeService).deleteAllByTestCaseIds(singleTestCaseId);
    verify(tmsTestCaseVersionService).deleteAllByTestCaseIds(singleTestCaseId);
    verify(tmsTestPlanTestCaseRepository).deleteAllByTestCaseIds(singleTestCaseId);
    verify(tmsTestCaseRepository).deleteAllByTestCaseIds(projectId, singleTestCaseId);
  }

  @Test
  void delete_WithBatchDeleteRequest_WhenTestCaseIsOutsideProject_ShouldNotDelete() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var deleteRequest = BatchDeleteTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .build();
    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of());

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.delete(membershipDetails, user, deleteRequest));
    assertEquals(NOT_FOUND, exception.getErrorType());

    verify(tmsTestCaseAttributeService, never()).deleteAllByTestCaseIds(any());
    verify(tmsTestCaseRepository, never()).deleteAllByTestCaseIds(any(), any());
  }

  @Test
  void deleteByTestFolderId_ShouldDeleteAllTestCasesInFolder() {
    var folderId = 5L;

    var membershipDetails = mock(MembershipDetails.class);
    var user = mock(ReportPortalUser.class);

    when(membershipDetails.getProjectId())
        .thenReturn(projectId);

    sut.deleteByTestFolderId(membershipDetails, user, folderId);

    verify(tmsTestCaseAttributeService).deleteAllByTestFolderId(projectId, folderId);
    verify(tmsTestCaseVersionService).deleteAllByTestFolderId(projectId, folderId);
    verify(tmsTestPlanTestCaseRepository).deleteAllByTestFolderId(projectId, folderId);
    verify(tmsTestCaseRepository).deleteTestCasesByFolderId(projectId, folderId);
  }

  @Test
  void patch_WithBatchPatchRequest_ShouldCallRepositoryPatch() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var testFolderId = 5L;
    var priority = "HIGH";

    var patchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(testFolderId)
        .priority(priority)
        .build();

    when(tmsTestFolderService.resolveTargetFolderId(projectId, testFolderId, null))
        .thenReturn(testFolderId);

    sut.patch(projectId, patchRequest);

    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
    verify(tmsTestFolderService).resolveTargetFolderId(projectId, testFolderId, null);
    verify(tmsTestCaseRepository).patch(projectId, testCaseIds, testFolderId, priority);
    verify(tmsTestCaseMapper).toBatchPatchTestCasesRS(testFolderId, patchRequest);
  }

  @Test
  void patch_WithBatchPatchRequest_WhenTestCaseIsOutsideProject_ShouldNotPatch() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var patchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(5L)
        .priority("HIGH")
        .build();
    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of());

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.patch(projectId, patchRequest));
    assertEquals(NOT_FOUND, exception.getErrorType());

    verify(tmsTestFolderService, never()).resolveTargetFolderId(any(Long.class), any(), any());
    verify(tmsTestCaseRepository, never()).patch(any(Long.class), any(), any(), any());
  }

  @Test
  void patch_WithOnlyTestFolderId_ShouldOnlyCallRepositoryPatch() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var testFolderId = 5L;

    var patchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(testFolderId)
        .priority(null)
        .build();

    when(tmsTestFolderService.resolveTargetFolderId(projectId, testFolderId, null))
        .thenReturn(testFolderId);

    sut.patch(projectId, patchRequest);

    verify(tmsTestCaseRepository, never()).findAllById(any());
    verify(tmsTestCaseAttributeService, never()).patchTestCaseAttributes(eq(projectId), any(), any());
    verify(tmsTestFolderService).resolveTargetFolderId(projectId, testFolderId, null);
    verify(tmsTestCaseRepository).patch(projectId, testCaseIds, testFolderId, null);
    verify(tmsTestCaseMapper).toBatchPatchTestCasesRS(testFolderId, patchRequest);
  }

  @Test
  void patch_WithWhitespaceOnlyPriorityAndTestFolderId_ShouldNotPatchPriority() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var testFolderId = 5L;

    var patchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(testFolderId)
        .priority("   ")
        .build();

    when(tmsTestFolderService.resolveTargetFolderId(projectId, testFolderId, null))
        .thenReturn(testFolderId);

    sut.patch(projectId, patchRequest);

    verify(tmsTestFolderService).resolveTargetFolderId(projectId, testFolderId, null);
    verify(tmsTestCaseRepository).patch(projectId, testCaseIds, testFolderId, null);
    verify(tmsTestCaseMapper).toBatchPatchTestCasesRS(testFolderId, patchRequest);
  }

  @Test
  void patch_WithOnlyPriority_ShouldOnlyCallRepositoryPatch() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var priority = "HIGH";

    var patchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(null)
        .priority(priority)
        .build();

    sut.patch(projectId, patchRequest);

    verify(tmsTestCaseRepository, never()).findAllById(any());
    verify(tmsTestCaseAttributeService, never()).patchTestCaseAttributes(eq(projectId), any(), any());
    verify(tmsTestFolderService, never()).resolveTargetFolderId(any(Long.class), any(), any());
    verify(tmsTestCaseRepository).patch(projectId, testCaseIds, null, priority);
    verify(tmsTestCaseMapper).toBatchPatchTestCasesRS(null, patchRequest);
  }

  @Test
  void patch_WithLowercasePriority_ShouldNormalizeToUpperCaseAndCallRepositoryPatch() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var priority = "low";

    var patchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(null)
        .priority(priority)
        .build();

    sut.patch(projectId, patchRequest);

    verify(tmsTestCaseRepository, never()).findAllById(any());
    verify(tmsTestCaseAttributeService, never()).patchTestCaseAttributes(eq(projectId), any(), any());
    verify(tmsTestFolderService, never()).resolveTargetFolderId(any(Long.class), any(), any());
    verify(tmsTestCaseRepository).patch(projectId, testCaseIds, null, "LOW");
    verify(tmsTestCaseMapper).toBatchPatchTestCasesRS(null, patchRequest);
  }

  @Test
  void patch_WithNullValuesOnly_ShouldNotCallAnyPatchMethods() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);

    var patchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(null)
        .priority(null)
        .build();

    sut.patch(projectId, patchRequest);

    verify(tmsTestCaseRepository, never()).findAllById(any());
    verify(tmsTestCaseAttributeService, never()).patchTestCaseAttributes(eq(projectId), any(), any());
    verify(tmsTestFolderService, never()).resolveTargetFolderId(any(Long.class), any(), any());
    verify(tmsTestCaseRepository, never()).patch(any(Long.class), any(), any(), any());
    verify(tmsTestCaseMapper).toBatchPatchTestCasesRS(null, patchRequest);
  }

  @Test
  void patch_WithBatchRequestAndNonExistentTestFolder_ShouldThrowReportPortalException() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var testFolderId = 999L;
    var priority = "HIGH";

    var patchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(testFolderId)
        .priority(priority)
        .build();

    when(tmsTestFolderService.resolveTargetFolderId(projectId, testFolderId, null))
        .thenThrow(new ReportPortalException(NOT_FOUND,
            TEST_FOLDER_NOT_FOUND_BY_ID.formatted(testFolderId, projectId)));

    assertThrows(ReportPortalException.class, () -> sut.patch(projectId, patchRequest));
    verify(tmsTestFolderService).resolveTargetFolderId(projectId, testFolderId, null);
    verify(tmsTestCaseRepository, never()).patch(any(Long.class), any(), any(), any());
    verify(tmsTestCaseRepository, never()).findAllById(any());
    verify(tmsTestCaseAttributeService, never()).patchTestCaseAttributes(eq(projectId), any(), any());
  }

  @Test
  void patch_NonExistentTestFolder_ShouldThrowReportPortalException() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var testFolderId = 999L;

    var patchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(testFolderId)
        .build();

    when(tmsTestFolderService.resolveTargetFolderId(projectId, testFolderId, null))
        .thenThrow(new ReportPortalException(NOT_FOUND,
            TEST_FOLDER_NOT_FOUND_BY_ID.formatted(testFolderId, projectId)));

    assertThrows(ReportPortalException.class, () -> sut.patch(projectId, patchRequest));
    verify(tmsTestFolderService).resolveTargetFolderId(projectId, testFolderId, null);
    verify(tmsTestCaseRepository, never()).patch(any(Long.class), any(), any(), any());
  }

  @Test
  void patch_WithTestFolder_ShouldCreateFolderAndCallRepositoryPatch() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var newFolderRQ = new NewTestFolderRQ();
    newFolderRQ.setName("New Folder");
    var resolvedFolderId = 10L;

    var patchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolder(newFolderRQ)
        .build();

    when(tmsTestFolderService.resolveTargetFolderId(projectId, null, newFolderRQ))
        .thenReturn(resolvedFolderId);

    sut.patch(projectId, patchRequest);

    verify(tmsTestFolderService).resolveTargetFolderId(projectId, null, newFolderRQ);
    verify(tmsTestCaseRepository).patch(projectId, testCaseIds, resolvedFolderId, null);
    verify(tmsTestCaseMapper).toBatchPatchTestCasesRS(resolvedFolderId, patchRequest);
  }

  @Test
  void patch_WithTestFolderAndPriority_ShouldCallRepositoryPatchWithBothValues() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var newFolderRQ = new NewTestFolderRQ();
    newFolderRQ.setName("New Folder");
    var resolvedFolderId = 10L;
    var priority = "HIGH";

    var patchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolder(newFolderRQ)
        .priority(priority)
        .build();

    when(tmsTestFolderService.resolveTargetFolderId(projectId, null, newFolderRQ))
        .thenReturn(resolvedFolderId);

    sut.patch(projectId, patchRequest);

    verify(tmsTestFolderService).resolveTargetFolderId(projectId, null, newFolderRQ);
    verify(tmsTestCaseRepository).patch(projectId, testCaseIds, resolvedFolderId, priority);
    verify(tmsTestCaseMapper).toBatchPatchTestCasesRS(resolvedFolderId, patchRequest);
  }

  @Test
  void patch_WithTestFolderIdAndTestFolder_ShouldUseResolvedFolderId() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var testFolderId = 5L;
    var newFolderRQ = new NewTestFolderRQ();
    newFolderRQ.setName("New Folder");

    var patchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(testFolderId)
        .testFolder(newFolderRQ)
        .build();

    when(tmsTestFolderService.resolveTargetFolderId(projectId, testFolderId, newFolderRQ))
        .thenReturn(testFolderId);

    sut.patch(projectId, patchRequest);

    verify(tmsTestFolderService).resolveTargetFolderId(projectId, testFolderId, newFolderRQ);
    verify(tmsTestCaseRepository).patch(projectId, testCaseIds, testFolderId, null);
    verify(tmsTestCaseMapper).toBatchPatchTestCasesRS(testFolderId, patchRequest);
  }

  @Test
  void patch_WithTestFolderWithNullName_ShouldNotResolveFolder() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var newFolderRQ = new NewTestFolderRQ();

    var patchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolder(newFolderRQ)
        .build();

    sut.patch(projectId, patchRequest);

    verify(tmsTestFolderService, never()).resolveTargetFolderId(any(Long.class), any(), any());
    verify(tmsTestCaseRepository, never()).patch(any(Long.class), any(), any(), any());
    verify(tmsTestCaseMapper).toBatchPatchTestCasesRS(null, patchRequest);
  }

  @Test
  void patch_WithTestFolderWithNullNameAndPriority_ShouldOnlyPatchPriority() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var newFolderRQ = new NewTestFolderRQ();
    var priority = "HIGH";

    var patchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolder(newFolderRQ)
        .priority(priority)
        .build();

    sut.patch(projectId, patchRequest);

    verify(tmsTestFolderService, never()).resolveTargetFolderId(any(Long.class), any(), any());
    verify(tmsTestCaseRepository).patch(projectId, testCaseIds, null, priority);
    verify(tmsTestCaseMapper).toBatchPatchTestCasesRS(null, patchRequest);
  }

  @Test
  void importFromFile_WithValidData_ShouldReturnImportResult() {
    var file = new MockMultipartFile("test.csv", "test.csv", "text/csv", "content".getBytes());

    var importRQ = new TmsTestCaseImportRQ();
    importRQ.setName("Test Case 1");
    importRQ.setFolderPath(null);

    var parseResult = TmsTestCaseImportParseResult.builder()
        .testCases(List.of(importRQ))
        .totalRows(1)
        .build();

    var savedTestCase = new TmsTestCase();
    savedTestCase.setId(100L);

    when(importerFactory.getImporter("test.csv")).thenReturn(importer);
    when(importer.parse(any(InputStream.class))).thenReturn(parseResult);
    when(tmsTestFolderService.existsById(projectId, testFolderId)).thenReturn(true);
    when(tmsTestFolderService.resolveFolderPathsBatch(eq(projectId), eq(testFolderId), anyList()))
        .thenReturn(Collections.emptyMap());
    when(tmsAttributeService.resolveAttributes(eq(projectId), anySet()))
        .thenReturn(Collections.emptyMap());
    when(tmsTestCaseMapper.convertFromImportRQ(eq(projectId), eq(importRQ), eq(testFolderId)))
        .thenReturn(savedTestCase);
    when(tmsTestCaseRepository.saveAll(anyList())).thenReturn(List.of(savedTestCase));
    when(tmsTestFolderService.getFoldersWithCountByIds(eq(projectId), any())).thenReturn(List.of(new TmsTestFolderRS()));
    when(tmsTestCaseVersionService.createDefaultTestCaseVersionsBatch(anyLong(), anyList(), anyList()))
        .thenReturn(Collections.singletonList(null));

    var result = sut.importFromFile(membershipDetails, user, testFolderId, null, file);

    assertNotNull(result);
    assertEquals(1, result.size());
    verify(importerFactory).getImporter("test.csv");
    verify(importer).parse(any(InputStream.class));
    verify(tmsTestCaseRepository).saveAll(anyList());
    verify(eventPublisher).publishEvent(any(com.epam.reportportal.base.core.events.domain.tms.TestCaseImportedEvent.class));
  }

  @Test
  void importFromFile_WithEmptyFile_ShouldThrowException() {
    var file = new MockMultipartFile("test.csv", "test.csv", "text/csv", "".getBytes());

    var parseResult = TmsTestCaseImportParseResult.builder()
        .testCases(Collections.emptyList())
        .totalRows(0)
        .build();

    when(importerFactory.getImporter("test.csv")).thenReturn(importer);
    when(importer.parse(any(InputStream.class))).thenReturn(parseResult);

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.importFromFile(membershipDetails, user, testFolderId, null, file));
    assertEquals(ErrorType.BAD_REQUEST_ERROR, exception.getErrorType());
    verify(tmsTestCaseRepository, never()).saveAll(any());
  }

  @Test
  void importFromFile_WithFolderPath_ShouldResolveAndCreateTestCases() throws IOException {
    var file = new MockMultipartFile("test.csv", "test.csv", "text/csv", "content".getBytes());

    var importRQ = new TmsTestCaseImportRQ();
    importRQ.setName("Test Case with Path");
    importRQ.setFolderPath(List.of("Folder1", "Folder2"));

    var parseResult = TmsTestCaseImportParseResult.builder()
        .testCases(List.of(importRQ))
        .totalRows(1)
        .build();

    var savedTestCase = new TmsTestCase();
    savedTestCase.setId(100L);
    var resolvedFolderId = 50L;

    when(importerFactory.getImporter("test.csv")).thenReturn(importer);
    when(importer.parse(any(InputStream.class))).thenReturn(parseResult);
    when(tmsTestFolderService.resolveFolderPathsBatch(eq(projectId), eq(null), anyList()))
        .thenReturn(Map.of("Folder1/Folder2", resolvedFolderId));
    when(tmsAttributeService.resolveAttributes(eq(projectId), anySet()))
        .thenReturn(Collections.emptyMap());
    when(tmsTestCaseMapper.convertFromImportRQ(eq(projectId), eq(importRQ), eq(resolvedFolderId)))
        .thenReturn(savedTestCase);
    when(tmsTestCaseRepository.saveAll(anyList())).thenReturn(List.of(savedTestCase));
    when(tmsTestFolderService.getFoldersWithCountByIds(eq(projectId), any())).thenReturn(List.of(new TmsTestFolderRS()));
    when(tmsTestCaseVersionService.createDefaultTestCaseVersionsBatch(anyLong(), anyList(), anyList()))
        .thenReturn(Collections.singletonList(null));

    var result = sut.importFromFile(membershipDetails, user, null, null, file);
    
    assertNotNull(result);
    assertEquals(1, result.size());
    verify(tmsTestFolderService).resolveFolderPathsBatch(eq(projectId), eq(null), anyList());
    verify(eventPublisher).publishEvent(any(com.epam.reportportal.base.core.events.domain.tms.TestCaseImportedEvent.class));
  }

  @Test
  void importFromFile_WithBaseFolderId_ShouldUseBaseFolderForTestCases() throws IOException {
    var file = new MockMultipartFile("test.csv", "test.csv", "text/csv", "content".getBytes());

    var importRQ = new TmsTestCaseImportRQ();
    importRQ.setName("Test Case");
    importRQ.setFolderPath(null);

    var parseResult = TmsTestCaseImportParseResult.builder()
        .testCases(List.of(importRQ))
        .totalRows(1)
        .build();

    var savedTestCase = new TmsTestCase();
    savedTestCase.setId(100L);

    when(importerFactory.getImporter("test.csv")).thenReturn(importer);
    when(importer.parse(any(InputStream.class))).thenReturn(parseResult);
    when(tmsTestFolderService.existsById(projectId, testFolderId)).thenReturn(true);
    when(tmsTestFolderService.resolveFolderPathsBatch(eq(projectId), eq(testFolderId), anyList()))
        .thenReturn(Collections.emptyMap());
    when(tmsAttributeService.resolveAttributes(eq(projectId), anySet()))
        .thenReturn(Collections.emptyMap());
    when(tmsTestCaseMapper.convertFromImportRQ(eq(projectId), eq(importRQ), eq(testFolderId)))
        .thenReturn(savedTestCase);
    when(tmsTestCaseRepository.saveAll(anyList())).thenReturn(List.of(savedTestCase));
    when(tmsTestCaseVersionService.createDefaultTestCaseVersionsBatch(anyLong(), anyList(), anyList()))
        .thenReturn(Collections.singletonList(null));

    var result = sut.importFromFile(membershipDetails, user, testFolderId, null, file);

    assertNotNull(result);
    verify(tmsTestFolderService).existsById(projectId, testFolderId);
    verify(tmsTestCaseMapper).convertFromImportRQ(projectId, importRQ, testFolderId);
    verify(eventPublisher).publishEvent(any(TestCaseImportedEvent.class));
  }

  @Test
  void importFromFile_WithBaseFolderName_ShouldCreateFolderAndUseIt() {
    var file = new MockMultipartFile("test.csv", "test.csv", "text/csv", "content".getBytes());
    var folderName = "New Import Folder";

    var importRQ = new TmsTestCaseImportRQ();
    importRQ.setName("Test Case");
    importRQ.setFolderPath(null);

    var parseResult = TmsTestCaseImportParseResult.builder()
        .testCases(List.of(importRQ))
        .totalRows(1)
        .build();

    var savedTestCase = new TmsTestCase();
    savedTestCase.setId(100L);
    var createdFolderId = 25L;

    when(importerFactory.getImporter("test.csv")).thenReturn(importer);
    when(importer.parse(any(InputStream.class))).thenReturn(parseResult);
    when(tmsTestFolderService.resolveFolderPath(projectId, null, List.of(folderName)))
        .thenReturn(createdFolderId);
    when(tmsTestFolderService.resolveFolderPathsBatch(
        eq(projectId), eq(createdFolderId), anyList())).thenReturn(Collections.emptyMap());
    when(tmsAttributeService.resolveAttributes(eq(projectId), anySet()))
        .thenReturn(Collections.emptyMap());
    when(tmsTestCaseMapper.convertFromImportRQ(eq(projectId), eq(importRQ), eq(createdFolderId)))
        .thenReturn(savedTestCase);
    when(tmsTestCaseRepository.saveAll(anyList())).thenReturn(List.of(savedTestCase));
    when(tmsTestCaseVersionService.createDefaultTestCaseVersionsBatch(anyLong(), anyList(), anyList()))
        .thenReturn(Collections.singletonList(null));

    var result = sut.importFromFile(membershipDetails, user, null, folderName, file);

    assertNotNull(result);
    verify(tmsTestFolderService).resolveFolderPath(projectId, null, List.of(folderName));
  }

  @Test
  void importFromFile_WithNonExistentFolderId_ShouldThrowException() {
    var file = new MockMultipartFile("test.csv", "test.csv", "text/csv", "content".getBytes());
    var nonExistentFolderId = 999L;

    var importRQ = new TmsTestCaseImportRQ();
    importRQ.setName("Test Case");

    var parseResult = TmsTestCaseImportParseResult.builder()
        .testCases(List.of(importRQ))
        .totalRows(1)
        .build();

    when(importerFactory.getImporter("test.csv")).thenReturn(importer);
    when(importer.parse(any(InputStream.class))).thenReturn(parseResult);
    when(tmsTestFolderService.existsById(projectId, nonExistentFolderId)).thenReturn(false);

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.importFromFile(membershipDetails, user, nonExistentFolderId, null, file));
    assertEquals(NOT_FOUND, exception.getErrorType());
    verify(tmsTestCaseRepository, never()).saveAll(any());
  }

  @Test
  void importFromFile_WithNoFolderAndNoPath_ShouldThrowException() {
    var file = new MockMultipartFile("test.csv", "test.csv", "text/csv", "content".getBytes());

    var importRQ = new TmsTestCaseImportRQ();
    importRQ.setName("Test Case without folder");
    importRQ.setFolderPath(null);

    var parseResult = TmsTestCaseImportParseResult.builder()
        .testCases(List.of(importRQ))
        .totalRows(1)
        .build();

    when(importerFactory.getImporter("test.csv")).thenReturn(importer);
    when(importer.parse(any(InputStream.class))).thenReturn(parseResult);

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.importFromFile(membershipDetails, user, null, null, file));
    assertEquals(ErrorType.BAD_REQUEST_ERROR, exception.getErrorType());
    verify(tmsTestCaseRepository, never()).saveAll(any());
  }

  @Test
  void importFromFile_WithMultipleTestCases_ShouldImportAll() {
    var file = new MockMultipartFile("test.csv", "test.csv", "text/csv", "content".getBytes());

    var importRQ1 = new TmsTestCaseImportRQ();
    importRQ1.setName("Test Case 1");
    importRQ1.setFolderPath(null);

    var importRQ2 = new TmsTestCaseImportRQ();
    importRQ2.setName("Test Case 2");
    importRQ2.setFolderPath(null);

    var parseResult = TmsTestCaseImportParseResult.builder()
        .testCases(List.of(importRQ1, importRQ2))
        .totalRows(2)
        .build();

    var savedTestCase1 = new TmsTestCase();
    savedTestCase1.setId(100L);
    var savedTestCase2 = new TmsTestCase();
    savedTestCase2.setId(101L);

    when(importerFactory.getImporter("test.csv")).thenReturn(importer);
    when(importer.parse(any(InputStream.class))).thenReturn(parseResult);
    when(tmsTestFolderService.existsById(projectId, testFolderId)).thenReturn(true);
    when(tmsTestFolderService.resolveFolderPathsBatch(eq(projectId), eq(testFolderId), anyList()))
        .thenReturn(Collections.emptyMap());
    when(tmsAttributeService.resolveAttributes(eq(projectId), anySet()))
        .thenReturn(Collections.emptyMap());
    when(tmsTestCaseMapper.convertFromImportRQ(eq(projectId), eq(importRQ1), eq(testFolderId)))
        .thenReturn(savedTestCase1);
    when(tmsTestCaseMapper.convertFromImportRQ(eq(projectId), eq(importRQ2), eq(testFolderId)))
        .thenReturn(savedTestCase2);
    when(tmsTestCaseRepository.saveAll(anyList()))
        .thenReturn(List.of(savedTestCase1, savedTestCase2));
    when(tmsTestFolderService.getFoldersWithCountByIds(eq(projectId), any())).thenReturn(List.of(new TmsTestFolderRS(), new TmsTestFolderRS()));
    when(tmsTestCaseVersionService.createDefaultTestCaseVersionsBatch(anyLong(), anyList(), anyList()))
        .thenReturn(Arrays.asList(null, null));

    var result = sut.importFromFile(membershipDetails, user, testFolderId, null, file);
    
    assertNotNull(result);
    assertEquals(2, result.size());
  }

  @Test
  void importFromFile_WithIOException_ShouldThrowException() throws IOException {
    var file = mock(MockMultipartFile.class);
    when(file.getOriginalFilename()).thenReturn("test.csv");
    when(file.getInputStream()).thenThrow(new IOException("File read error"));
    when(importerFactory.getImporter("test.csv")).thenReturn(importer);

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.importFromFile(membershipDetails, user, testFolderId, null, file));
    assertEquals(ErrorType.BAD_REQUEST_ERROR, exception.getErrorType());
    assertTrue(exception.getMessage().contains("Failed to read file"));
  }

  @Test
  void importFromFile_WithAttributes_ShouldResolveAndCreateAttributes() {
    var file = new MockMultipartFile("test.csv", "test.csv", "text/csv", "content".getBytes());

    var attrImportRQ = new TmsTestCaseAttributeImportRQ();
    attrImportRQ.setKey("priority:high");

    var importRQ = new TmsTestCaseImportRQ();
    importRQ.setName("Test Case with Attributes");
    importRQ.setFolderPath(null);
    importRQ.setAttributes(List.of(attrImportRQ));

    var parseResult = TmsTestCaseImportParseResult.builder()
        .testCases(List.of(importRQ))
        .totalRows(1)
        .build();

    var savedTestCase = new TmsTestCase();
    savedTestCase.setId(100L);

    when(importerFactory.getImporter("test.csv")).thenReturn(importer);
    when(importer.parse(any(InputStream.class))).thenReturn(parseResult);
    when(tmsTestFolderService.existsById(projectId, testFolderId)).thenReturn(true);
    when(tmsTestFolderService.resolveFolderPathsBatch(eq(projectId), eq(testFolderId), anyList()))
        .thenReturn(Collections.emptyMap());
    when(tmsAttributeService.resolveAttributes(eq(projectId), anySet()))
        .thenReturn(Map.of("priority:high", 200L));
    when(tmsTestCaseMapper.convertFromImportRQ(eq(projectId), eq(importRQ), eq(testFolderId)))
        .thenReturn(savedTestCase);
    when(tmsTestCaseRepository.saveAll(anyList())).thenReturn(List.of(savedTestCase));
    when(tmsTestCaseVersionService.createDefaultTestCaseVersionsBatch(anyLong(), anyList(), anyList()))
        .thenReturn(Collections.singletonList(null));

    var result = sut.importFromFile(membershipDetails, user, testFolderId, null, file);

    assertNotNull(result);
    verify(tmsAttributeService).resolveAttributes(eq(projectId), anySet());
    verify(tmsTestCaseAttributeService).createTestCaseAttributesByIds(
        eq(savedTestCase), eq(List.of(200L)));
  }

  @Test
  void exportToFile_WithSpecificIds_ShouldExportSpecificTestCasesInRequestOrder() {
    var testCaseIds = List.of(2L, 1L);
    var format = "JSON";
    var includeAttachments = true;
    var testCase1 = new TmsTestCase();
    testCase1.setId(1L);
    var testCase2 = new TmsTestCase();
    testCase2.setId(2L);
    var rs1 = new TmsTestCaseRS();
    rs1.setId(1L);
    var rs2 = new TmsTestCaseRS();
    rs2.setId(2L);
    ReflectionTestUtils.setField(sut, "entityManager", entityManager);

    when(exporterFactory.getExporter(format)).thenReturn(exporter);
    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(testCaseIds);
    when(tmsTestCaseRepository.findByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of(testCase1, testCase2));
    when(tmsTestCaseVersionService.getDefaultVersions(testCaseIds)).thenReturn(Map.of());
    when(tmsTestCaseExecutionService.getLastTestCasesExecutionsByTestCaseIds(testCaseIds))
        .thenReturn(Map.of());
    when(tmsTestCaseMapper.convert(testCase1, null, null, null)).thenReturn(rs1);
    when(tmsTestCaseMapper.convert(testCase2, null, null, null)).thenReturn(rs2);
    var exported = new ArrayList<TmsTestCaseRS>();
    doAnswer(invocation -> {
      Stream<TmsTestCaseRS> stream = invocation.getArgument(0);
      stream.forEach(exported::add);
      return null;
    }).when(exporter).export(any(), eq(includeAttachments), eq(response));

    sut.exportToFile(projectId, testCaseIds, format, includeAttachments, response);

    assertEquals(List.of(rs2, rs1), exported);
    verify(tmsTestCaseRepository, never()).findByProjectIdAndId(anyLong(), anyLong());
    verify(entityManager).clear();
  }

  @Test
  void exportToFile_WithUnknownId_ThrowsNotFound() {
    var testCaseIds = List.of(1L, 999L);
    when(exporterFactory.getExporter("JSON")).thenReturn(exporter);
    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of(1L));

    assertThrows(ReportPortalException.class,
        () -> sut.exportToFile(projectId, testCaseIds, "JSON", false, response));

    verify(exporter, never()).export(any(), anyBoolean(), any());
  }

  @Test
  void exportToFile_WithoutIds_ShouldExportAllTestCasesInChunks() {
    var format = "CSV";
    var includeAttachments = false;
    var allIds = LongStream.rangeClosed(1, 1200).boxed().toList();
    ReflectionTestUtils.setField(sut, "entityManager", entityManager);

    when(exporterFactory.getExporter(format)).thenReturn(exporter);
    when(tmsTestCaseRepository.findIdsByProjectId(projectId)).thenReturn(allIds);
    when(tmsTestCaseRepository.findByProjectIdAndIds(eq(projectId), anyList()))
        .thenAnswer(invocation -> {
          List<Long> ids = invocation.getArgument(1);
          return ids.stream().map(id -> {
            var tc = new TmsTestCase();
            tc.setId(id);
            return tc;
          }).toList();
        });
    when(tmsTestCaseVersionService.getDefaultVersions(anyList())).thenReturn(Map.of());
    when(tmsTestCaseMapper.convert(any(TmsTestCase.class), isNull(), isNull()))
        .thenAnswer(invocation -> {
          var rs = new TmsTestCaseRS();
          rs.setId(((TmsTestCase) invocation.getArgument(0)).getId());
          return rs;
        });
    var exported = new ArrayList<TmsTestCaseRS>();
    doAnswer(invocation -> {
      Stream<TmsTestCaseRS> stream = invocation.getArgument(0);
      stream.forEach(exported::add);
      return null;
    }).when(exporter).export(any(), eq(includeAttachments), eq(response));

    sut.exportToFile(projectId, null, format, includeAttachments, response);

    assertEquals(1200, exported.size());
    // 1200 ids -> chunks of 500, 500 and 200
    verify(tmsTestCaseRepository, times(3)).findByProjectIdAndIds(eq(projectId), anyList());
    verify(tmsTestCaseRepository, never()).findByProjectId(anyLong());
    verify(entityManager, times(3)).clear();
    verifyNoInteractions(tmsTestCaseExecutionService);
  }

  @Test
  void getTestCasesByCriteria_WithContent_ShouldReturnPagedResults() {
    var filter = mock(Filter.class);
    var pageable = PageRequest.of(0, 10);
    var testCaseIds = List.of(testCaseId);
    var testCaseIdsPage = new PageImpl<>(testCaseIds, pageable, 1);
    var testCases = List.of(testCase);
    var defaultVersions = Map.of(testCaseId, testCaseVersion);
    var lastExecutions = Map.of(testCaseId, testCaseExecution);
    var convertedPage = new PageImpl<>(List.of(testCaseRS), pageable, 1);

    when(tmsTestCaseFilterableRepository.findIdsByProjectIdAndFilter(projectId, filter, pageable))
        .thenReturn(testCaseIdsPage);
    when(tmsTestCaseVersionService.getDefaultVersions(testCaseIds)).thenReturn(defaultVersions);
    when(tmsTestCaseRepository.findByProjectIdAndIds(projectId, testCaseIds)).thenReturn(testCases);
    when(tmsTestCaseExecutionService.getLastTestCasesExecutionsByTestCaseIds(testCaseIds))
        .thenReturn(lastExecutions);
    when(tmsTestCaseMapper.convert(testCases, defaultVersions, lastExecutions, Map.of(), pageable, 1L))
        .thenReturn(convertedPage);

    var result = sut.getTestCasesByCriteria(projectId, filter, pageable);

    assertNotNull(result);
    assertNotNull(result.getContent());
    assertEquals(1, result.getContent().size());
    verify(tmsTestCaseFilterableRepository).findIdsByProjectIdAndFilter(projectId, filter,
        pageable);
    verify(tmsTestCaseVersionService).getDefaultVersions(testCaseIds);
    verify(tmsTestCaseRepository).findByProjectIdAndIds(projectId, testCaseIds);
    verify(tmsTestCaseExecutionService).getLastTestCasesExecutionsByTestCaseIds(testCaseIds);
    verify(tmsTestCaseMapper).convert(testCases, defaultVersions, lastExecutions, Map.of(), pageable, 1L);
  }

  @Test
  void getTestCasesByCriteria_WithNoContent_ShouldReturnEmptyPage() {
    var filter = mock(Filter.class);
    var pageable = PageRequest.of(0, 10);
    var emptyPage = new PageImpl<Long>(Collections.emptyList(), pageable, 0);

    when(tmsTestCaseFilterableRepository.findIdsByProjectIdAndFilter(projectId, filter, pageable))
        .thenReturn(emptyPage);

    var result = sut.getTestCasesByCriteria(projectId, filter, pageable);

    assertNotNull(result);
    assertNotNull(result.getContent());
    assertEquals(0, result.getContent().size());
    verify(tmsTestCaseFilterableRepository).findIdsByProjectIdAndFilter(projectId, filter,
        pageable);
    verify(tmsTestCaseVersionService, never()).getDefaultVersions(any());
    verify(tmsTestCaseRepository, never()).findByProjectIdAndIds(any(Long.class), any());
    verify(tmsTestCaseExecutionService, never()).getLastTestCasesExecutionsByTestCaseIds(any());
    verify(tmsTestCaseMapper, never())
        .convert(any(List.class), any(Map.class), any(Map.class), any(), any(), any(Long.class));
  }

  @Test
  void getTestCasesByCriteria_WithNullFilter_ShouldReturnPagedResults() {
    var pageable = PageRequest.of(0, 20);
    var testCaseIds = List.of(testCaseId);
    var testCaseIdsPage = new PageImpl<>(testCaseIds, pageable, 1);
    var testCases = List.of(testCase);
    var defaultVersions = Map.of(testCaseId, testCaseVersion);
    var lastExecutions = Map.of(testCaseId, testCaseExecution);
    var convertedPage = new PageImpl<>(List.of(testCaseRS), pageable, 1);

    when(tmsTestCaseFilterableRepository.findIdsByProjectIdAndFilter(
        eq(projectId), any(), eq(pageable))).thenReturn(testCaseIdsPage);
    when(tmsTestCaseVersionService.getDefaultVersions(testCaseIds)).thenReturn(defaultVersions);
    when(tmsTestCaseRepository.findByProjectIdAndIds(projectId, testCaseIds)).thenReturn(testCases);
    when(tmsTestCaseExecutionService.getLastTestCasesExecutionsByTestCaseIds(testCaseIds))
        .thenReturn(lastExecutions);
    when(tmsTestCaseMapper.convert(testCases, defaultVersions, lastExecutions, Map.of(), pageable, 1L))
        .thenReturn(convertedPage);

    var result = sut.getTestCasesByCriteria(projectId, null, pageable);

    assertNotNull(result);
    assertEquals(1, result.getContent().size());
    verify(tmsTestCaseFilterableRepository)
        .findIdsByProjectIdAndFilter(eq(projectId), any(), eq(pageable));
  }

  @Test
  void getTestCasesByCriteria_WithMultipleTestCases_ShouldReturnOrderedResults() {
    var filter = mock(Filter.class);
    var pageable = PageRequest.of(0, 10);

    var testCase1 = new TmsTestCase();
    testCase1.setId(1L);
    var testCase2 = new TmsTestCase();
    testCase2.setId(2L);
    var testCase3 = new TmsTestCase();
    testCase3.setId(3L);

    var testCaseIds = List.of(3L, 1L, 2L);
    var testCaseIdsPage = new PageImpl<>(testCaseIds, pageable, 3);
    var testCases = List.of(testCase1, testCase2, testCase3);
    var defaultVersions = Map.of(1L, testCaseVersion, 2L, testCaseVersion, 3L, testCaseVersion);
    var lastExecutions = Map.of(1L, testCaseExecution, 2L, testCaseExecution, 3L,
        testCaseExecution);
    var convertedPage = new PageImpl<>(List.of(testCaseRS), pageable, 3);

    when(tmsTestCaseFilterableRepository.findIdsByProjectIdAndFilter(projectId, filter, pageable))
        .thenReturn(testCaseIdsPage);
    when(tmsTestCaseVersionService.getDefaultVersions(testCaseIds)).thenReturn(defaultVersions);
    when(tmsTestCaseRepository.findByProjectIdAndIds(projectId, testCaseIds)).thenReturn(testCases);
    when(tmsTestCaseExecutionService.getLastTestCasesExecutionsByTestCaseIds(testCaseIds))
        .thenReturn(lastExecutions);
    when(tmsTestCaseMapper.convert(
        any(List.class), eq(defaultVersions), eq(lastExecutions), any(), eq(pageable), eq(3L)))
        .thenReturn(convertedPage);

    var result = sut.getTestCasesByCriteria(projectId, filter, pageable);

    assertNotNull(result);
    verify(tmsTestCaseFilterableRepository).findIdsByProjectIdAndFilter(projectId, filter,
        pageable);
    verify(tmsTestCaseVersionService).getDefaultVersions(testCaseIds);
    verify(tmsTestCaseRepository).findByProjectIdAndIds(projectId, testCaseIds);
    verify(tmsTestCaseExecutionService).getLastTestCasesExecutionsByTestCaseIds(testCaseIds);
    verify(tmsTestCaseMapper).convert(
        any(List.class), eq(defaultVersions), eq(lastExecutions), any(), eq(pageable), eq(3L));
  }

  @Test
  void deleteAttributesFromTestCase_WhenTestCaseExists_ShouldDeleteAttributes() {
    var attributeIds = Arrays.asList(1L, 2L, 3L);
    when(tmsTestCaseRepository.existsByTestFolder_Project_IdAndId(projectId, testCaseId))
        .thenReturn(true);

    sut.deleteAttributesFromTestCase(projectId, testCaseId, attributeIds);

    verify(tmsTestCaseRepository).existsByTestFolder_Project_IdAndId(projectId, testCaseId);
    verify(tmsTestCaseAttributeService).deleteByTestCaseIdAndAttributeIds(testCaseId, attributeIds);
  }

  @Test
  void deleteAttributesFromTestCase_WhenTestCaseDoesNotExist_ShouldThrowNotFoundException() {
    var attributeIds = Arrays.asList(1L, 2L, 3L);
    when(tmsTestCaseRepository.existsByTestFolder_Project_IdAndId(projectId, testCaseId))
        .thenReturn(false);

    assertThrows(ReportPortalException.class,
        () -> sut.deleteAttributesFromTestCase(projectId, testCaseId, attributeIds));
    verify(tmsTestCaseRepository).existsByTestFolder_Project_IdAndId(projectId, testCaseId);
    verify(tmsTestCaseAttributeService, never()).deleteByTestCaseIdAndAttributeIds(any(), any());
  }

  @Test
  void deleteAttributesFromTestCase_WithSingleAttribute_ShouldDeleteAttributes() {
    var attributeIds = List.of(1L);
    when(tmsTestCaseRepository.existsByTestFolder_Project_IdAndId(projectId, testCaseId))
        .thenReturn(true);

    sut.deleteAttributesFromTestCase(projectId, testCaseId, attributeIds);

    verify(tmsTestCaseRepository).existsByTestFolder_Project_IdAndId(projectId, testCaseId);
    verify(tmsTestCaseAttributeService).deleteByTestCaseIdAndAttributeIds(testCaseId, attributeIds);
  }

  @Test
  void patchTestCaseAttributes_WithBothAddAndRemove_ShouldExecuteBothOperations() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var keysToRemove = Set.of("key1", "key2");
    var keysToAdd = Set.of("key4", "key5");

    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(testCaseIds)
        .attributeKeysToRemove(keysToRemove)
        .attributeKeysToAdd(keysToAdd)
        .build();

    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of(1L, 2L, 3L));
    when(tmsAttributeService.findExistingTagIdsByKeys(eq(projectId), eq(Set.of("key1", "key2"))))
        .thenReturn(List.of(1L, 2L));
    when(tmsAttributeService.resolveTagIdsByKeys(eq(projectId), eq(Set.of("key4", "key5"))))
        .thenReturn(List.of(4L, 5L));

    sut.patchTestCaseAttributes(projectId, patchRequest);

    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
    verify(tmsTestCaseAttributeService).deleteByTestCaseIdsAndAttributeIds(
        eq(testCaseIds), eq(List.of(1L, 2L)));
    verify(tmsTestCaseAttributeService).addAttributesToTestCases(
        eq(testCaseIds), eq(List.of(4L, 5L)));
  }

  @Test
  void patchTestCaseAttributes_WithOnlyAdd_ShouldOnlyExecuteAddOperation() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var keysToAdd = Set.of("key4", "key5");

    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(testCaseIds)
        .attributeKeysToRemove(null)
        .attributeKeysToAdd(keysToAdd)
        .build();

    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of(1L, 2L, 3L));
    when(tmsAttributeService.resolveTagIdsByKeys(eq(projectId), eq(Set.of("key4", "key5"))))
        .thenReturn(List.of(4L, 5L));

    sut.patchTestCaseAttributes(projectId, patchRequest);

    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
    verify(tmsTestCaseAttributeService, never()).deleteByTestCaseIdsAndAttributeIds(any(), any());
    verify(tmsTestCaseAttributeService).addAttributesToTestCases(
        eq(testCaseIds), eq(List.of(4L, 5L)));
  }

  @Test
  void patchTestCaseAttributes_WithOnlyRemove_ShouldOnlyExecuteRemoveOperation() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var keysToRemove = Set.of("key1", "key2");

    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(testCaseIds)
        .attributeKeysToRemove(keysToRemove)
        .attributeKeysToAdd(null)
        .build();

    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of(1L, 2L, 3L));
    when(tmsAttributeService.findExistingTagIdsByKeys(eq(projectId), eq(Set.of("key1", "key2"))))
        .thenReturn(List.of(1L, 2L));

    sut.patchTestCaseAttributes(projectId, patchRequest);

    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
    verify(tmsTestCaseAttributeService).deleteByTestCaseIdsAndAttributeIds(
        eq(testCaseIds), eq(List.of(1L, 2L)));
    verify(tmsTestCaseAttributeService, never()).addAttributesToTestCases(any(), any());
  }

  @Test
  void patchTestCaseAttributes_WithIntersectingAttributes_ShouldExcludeIntersection() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var keysToRemove = Set.of("key1", "key2", "key3");
    var keysToAdd = Set.of("key2", "key3", "key4");

    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(testCaseIds)
        .attributeKeysToRemove(keysToRemove)
        .attributeKeysToAdd(keysToAdd)
        .build();

    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of(1L, 2L, 3L));
    when(tmsAttributeService.findExistingTagIdsByKeys(eq(projectId), eq(Set.of("key1"))))
        .thenReturn(List.of(1L));
    when(tmsAttributeService.resolveTagIdsByKeys(eq(projectId), eq(Set.of("key4"))))
        .thenReturn(List.of(4L));

    sut.patchTestCaseAttributes(projectId, patchRequest);

    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
    verify(tmsTestCaseAttributeService).deleteByTestCaseIdsAndAttributeIds(
        eq(testCaseIds), eq(List.of(1L)));
    verify(tmsTestCaseAttributeService).addAttributesToTestCases(
        eq(testCaseIds), eq(List.of(4L)));
  }

  @Test
  void patchTestCaseAttributes_WithEmptyLists_ShouldNotExecuteAnyOperations() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);

    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(testCaseIds)
        .attributeKeysToRemove(Collections.emptySet())
        .attributeKeysToAdd(Collections.emptySet())
        .build();

    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of(1L, 2L, 3L));

    sut.patchTestCaseAttributes(projectId, patchRequest);

    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
    verify(tmsTestCaseAttributeService, never()).deleteByTestCaseIdsAndAttributeIds(any(), any());
    verify(tmsTestCaseAttributeService, never()).addAttributesToTestCases(any(), any());
  }

  @Test
  void patchTestCaseAttributes_WithNonExistentTestCase_ShouldThrowNotFoundException() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var keysToAdd = Set.of("key4", "key5");

    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(testCaseIds)
        .attributeKeysToRemove(null)
        .attributeKeysToAdd(keysToAdd)
        .build();

    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of(1L, 2L));

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.patchTestCaseAttributes(projectId, patchRequest));
    assertEquals(NOT_FOUND, exception.getErrorType());
    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
    verify(tmsTestCaseAttributeService, never()).deleteByTestCaseIdsAndAttributeIds(any(), any());
    verify(tmsTestCaseAttributeService, never()).addAttributesToTestCases(any(), any());
  }

  @Test
  void patchTestCaseAttributes_WithCompleteIntersection_ShouldNotExecuteAnyOperations() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var keysToRemove = Set.of("key1", "key2");
    var keysToAdd = Set.of("key1", "key2");

    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(testCaseIds)
        .attributeKeysToRemove(keysToRemove)
        .attributeKeysToAdd(keysToAdd)
        .build();

    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of(1L, 2L, 3L));

    sut.patchTestCaseAttributes(projectId, patchRequest);

    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
    verify(tmsAttributeService, never()).findExistingTagIdsByKeys(any(), any());
    verify(tmsAttributeService, never()).resolveTagIdsByKeys(any(), any());
    verify(tmsTestCaseAttributeService, never()).deleteByTestCaseIdsAndAttributeIds(any(), any());
    verify(tmsTestCaseAttributeService, never()).addAttributesToTestCases(any(), any());
  }

  @Test
  void validateTestCasesExist_WhenAllTestCasesExist_ShouldNotThrowException() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of(1L, 2L, 3L));

    assertDoesNotThrow(() -> sut.validateTestCasesExist(projectId, testCaseIds));
    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
  }

  @Test
  void validateTestCasesExist_WhenSomeTestCasesDoNotExist_ShouldThrowNotFoundException() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of(1L, 2L));

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.validateTestCasesExist(projectId, testCaseIds));
    assertEquals(NOT_FOUND, exception.getErrorType());
    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
  }

  @Test
  void validateTestCasesExist_WhenNoTestCasesExist_ShouldThrowNotFoundException() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(Collections.emptyList());

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.validateTestCasesExist(projectId, testCaseIds));
    assertEquals(NOT_FOUND, exception.getErrorType());
    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
  }

  @Test
  void validateTestCasesExist_WithSingleTestCase_WhenExists_ShouldNotThrowException() {
    var testCaseIds = List.of(1L);
    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of(1L));

    assertDoesNotThrow(() -> sut.validateTestCasesExist(projectId, testCaseIds));
    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
  }

  @Test
  void validateTestCasesExist_WithSingleTestCase_WhenDoesNotExist_ShouldThrowNotFoundException() {
    var testCaseIds = List.of(1L);
    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(Collections.emptyList());

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.validateTestCasesExist(projectId, testCaseIds));
    assertEquals(NOT_FOUND, exception.getErrorType());
    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
  }

  @Test
  void validateTestCasesExist_WithEmptyList_ShouldNotThrowException() {
    var emptyTestCaseIds = Collections.<Long>emptyList();
    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, emptyTestCaseIds))
        .thenReturn(Collections.emptyList());

    assertDoesNotThrow(() -> sut.validateTestCasesExist(projectId, emptyTestCaseIds));
    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, emptyTestCaseIds);
  }

  @Test
  void validateTestCasesExist_WithMultipleNonExistentTestCases_ShouldThrowExceptionWithAllMissingIds() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L, 4L, 5L);
    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of(2L, 4L));

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.validateTestCasesExist(projectId, testCaseIds));
    assertEquals(NOT_FOUND, exception.getErrorType());
    assertTrue(exception.getMessage().contains("1"));
    assertTrue(exception.getMessage().contains("3"));
    assertTrue(exception.getMessage().contains("5"));
    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
  }

  @Test
  void duplicate_WithMembershipDetailsAndUser_ShouldPublishCreatedEvent() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);

    var testCaseIds = List.of(1L);
    var targetFolderId = 10L;
    var duplicateRequest = BatchDuplicateTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(targetFolderId)
        .build();

    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of(1L));
    when(tmsTestFolderService.resolveTargetFolderId(projectId, targetFolderId, null))
        .thenReturn(targetFolderId);

    var originalTestCase = new TmsTestCase();
    originalTestCase.setId(1L);
    originalTestCase.setName("Original Test Case");
    originalTestCase.setTestFolder(testFolder);
    var duplicatedTestCase = new TmsTestCase();
    duplicatedTestCase.setId(20L);
    duplicatedTestCase.setName("Original Test Case (Copy)");
    var originalVersion = new TmsTestCaseVersion();
    var duplicatedVersion = new TmsTestCaseVersion();
    var duplicatedTestCaseRS = new TmsTestCaseRS();
    duplicatedTestCaseRS.setId(20L);

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase));
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion);
    when(tmsTestFolderService.getEntityById(projectId, targetFolderId)).thenReturn(testFolder);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase, testFolder))
        .thenReturn(duplicatedTestCase);
    when(tmsTestCaseRepository.save(duplicatedTestCase)).thenReturn(duplicatedTestCase);
    when(tmsTestCaseVersionService.duplicateDefaultVersion(duplicatedTestCase, originalVersion))
        .thenReturn(duplicatedVersion);
    when(tmsTestCaseMapper.convert(duplicatedTestCase, duplicatedVersion, null))
        .thenReturn(duplicatedTestCaseRS);

    var result = sut.duplicate(membershipDetails, user, duplicateRequest);

    assertNotNull(result);
    assertEquals(targetFolderId, result.getTestFolderId());
    assertNotNull(result.getTestCases());
    assertEquals(1, result.getTestCases().size());
    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
    verify(tmsTestFolderService).resolveTargetFolderId(projectId, targetFolderId, null);
    verify(tmsTestCaseRepository).save(duplicatedTestCase);
    verify(tmsTestCaseVersionService).duplicateDefaultVersion(duplicatedTestCase, originalVersion);
    verify(eventPublisher).publishEvent(any(TestCaseCreatedEvent.class));
  }

  @Test
  void duplicate_WithValidTestCaseIds_ShouldDuplicateTestCases() {
    var testCaseIds = Arrays.asList(1L, 2L);
    var targetFolderId = 10L;
    var duplicateRequest = BatchDuplicateTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(targetFolderId)
        .build();

    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of(1L, 2L));
    when(tmsTestFolderService.resolveTargetFolderId(projectId, targetFolderId, null))
        .thenReturn(targetFolderId);

    var originalTestCase1 = new TmsTestCase();
    originalTestCase1.setId(1L);
    originalTestCase1.setName("Test Case 1");
    originalTestCase1.setTestFolder(testFolder);
    var duplicatedTestCase1 = new TmsTestCase();
    duplicatedTestCase1.setId(11L);
    duplicatedTestCase1.setName("Test Case 1 (Copy)");
    var originalVersion1 = new TmsTestCaseVersion();
    var duplicatedVersion1 = new TmsTestCaseVersion();
    var duplicatedTestCaseRS1 = new TmsTestCaseRS();
    duplicatedTestCaseRS1.setId(11L);

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase1));
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion1);
    when(tmsTestFolderService.getEntityById(projectId, targetFolderId)).thenReturn(testFolder);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase1, testFolder))
        .thenReturn(duplicatedTestCase1);
    when(tmsTestCaseRepository.save(duplicatedTestCase1)).thenReturn(duplicatedTestCase1);
    when(tmsTestCaseVersionService.duplicateDefaultVersion(duplicatedTestCase1, originalVersion1))
        .thenReturn(duplicatedVersion1);
    when(tmsTestCaseMapper.convert(duplicatedTestCase1, duplicatedVersion1, null))
        .thenReturn(duplicatedTestCaseRS1);

    var originalTestCase2 = new TmsTestCase();
    originalTestCase2.setId(2L);
    originalTestCase2.setName("Test Case 2");
    originalTestCase2.setTestFolder(testFolder);
    var duplicatedTestCase2 = new TmsTestCase();
    duplicatedTestCase2.setId(12L);
    duplicatedTestCase2.setName("Test Case 2 (Copy)");
    var originalVersion2 = new TmsTestCaseVersion();
    var duplicatedVersion2 = new TmsTestCaseVersion();
    var duplicatedTestCaseRS2 = new TmsTestCaseRS();
    duplicatedTestCaseRS2.setId(12L);

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 2L))
        .thenReturn(Optional.of(originalTestCase2));
    when(tmsTestCaseVersionService.getDefaultVersion(2L)).thenReturn(originalVersion2);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase2, testFolder))
        .thenReturn(duplicatedTestCase2);
    when(tmsTestCaseRepository.save(duplicatedTestCase2)).thenReturn(duplicatedTestCase2);
    when(tmsTestCaseVersionService.duplicateDefaultVersion(duplicatedTestCase2, originalVersion2))
        .thenReturn(duplicatedVersion2);
    when(tmsTestCaseMapper.convert(duplicatedTestCase2, duplicatedVersion2, null))
        .thenReturn(duplicatedTestCaseRS2);

    var result = sut.duplicate(membershipDetails, user, duplicateRequest);

    assertNotNull(result);
    assertEquals(targetFolderId, result.getTestFolderId());
    assertNotNull(result.getTestCases());
    assertEquals(2, result.getTestCases().size());
    assertEquals(duplicatedTestCaseRS1.getId(), result.getTestCases().get(0).getId());
    assertEquals(duplicatedTestCaseRS2.getId(), result.getTestCases().get(1).getId());
    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
    verify(tmsTestFolderService).resolveTargetFolderId(projectId, targetFolderId, null);
    verify(tmsTestCaseRepository).save(duplicatedTestCase1);
    verify(tmsTestCaseRepository).save(duplicatedTestCase2);
    verify(tmsTestCaseVersionService).duplicateDefaultVersion(duplicatedTestCase1,
        originalVersion1);
    verify(tmsTestCaseVersionService).duplicateDefaultVersion(duplicatedTestCase2,
        originalVersion2);
  }

  @Test
  void duplicate_WithTestFolder_ShouldDuplicateTestCases() {
    var testCaseIds = List.of(1L);
    var testFolder = new NewTestFolderRQ();
    testFolder.setName("New Target Folder");
    var targetFolderId = 15L;

    var duplicateRequest = BatchDuplicateTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolder(testFolder)
        .build();

    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of(1L));
    when(tmsTestFolderService.resolveTargetFolderId(projectId, null, testFolder))
        .thenReturn(targetFolderId);

    var originalTestCase = new TmsTestCase();
    originalTestCase.setId(1L);
    originalTestCase.setName("Original Test Case");
    originalTestCase.setTestFolder(this.testFolder);
    var duplicatedTestCase = new TmsTestCase();
    duplicatedTestCase.setId(20L);
    duplicatedTestCase.setName("Original Test Case (Copy)");
    var originalVersion = new TmsTestCaseVersion();
    var duplicatedVersion = new TmsTestCaseVersion();
    var duplicatedTestCaseRS = new TmsTestCaseRS();
    duplicatedTestCaseRS.setId(20L);

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase));
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion);
    when(tmsTestFolderService.getEntityById(projectId, targetFolderId)).thenReturn(this.testFolder);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase, this.testFolder))
        .thenReturn(duplicatedTestCase);
    when(tmsTestCaseRepository.save(duplicatedTestCase)).thenReturn(duplicatedTestCase);
    when(tmsTestCaseVersionService.duplicateDefaultVersion(duplicatedTestCase, originalVersion))
        .thenReturn(duplicatedVersion);
    when(tmsTestCaseMapper.convert(duplicatedTestCase, duplicatedVersion, null))
        .thenReturn(duplicatedTestCaseRS);

    var result = sut.duplicate(membershipDetails, user, duplicateRequest);

    assertNotNull(result);
    assertEquals(targetFolderId, result.getTestFolderId());
    assertNotNull(result.getTestCases());
    assertEquals(1, result.getTestCases().size());
    assertEquals(duplicatedTestCaseRS.getId(), result.getTestCases().get(0).getId());
    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
    verify(tmsTestFolderService).resolveTargetFolderId(projectId, null, testFolder);
    verify(tmsTestCaseRepository).save(duplicatedTestCase);
    verify(tmsTestCaseVersionService).duplicateDefaultVersion(duplicatedTestCase, originalVersion);
  }

  @Test
  void duplicate_WithEmptyTagsTaggedTestCase_ShouldDuplicateTestCaseWithoutEmptyTags() {
    var testCaseIds = List.of(1L);
    var targetFolderId = 10L;
    var duplicateRequest = BatchDuplicateTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(targetFolderId)
        .build();

    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of(1L));
    when(tmsTestFolderService.resolveTargetFolderId(projectId, targetFolderId, null))
        .thenReturn(targetFolderId);

    var originalTestCase = new TmsTestCase();
    originalTestCase.setId(1L);
    originalTestCase.setAttributes(Set.of());
    originalTestCase.setTestFolder(testFolder);
    var duplicatedTestCase = new TmsTestCase();
    duplicatedTestCase.setId(11L);
    var originalVersion = new TmsTestCaseVersion();
    var duplicatedVersion = new TmsTestCaseVersion();
    var duplicatedTestCaseRS = new TmsTestCaseRS();
    duplicatedTestCaseRS.setId(11L);

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase));
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion);
    when(tmsTestFolderService.getEntityById(projectId, targetFolderId)).thenReturn(testFolder);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase, testFolder))
        .thenReturn(duplicatedTestCase);
    when(tmsTestCaseRepository.save(duplicatedTestCase)).thenReturn(duplicatedTestCase);
    when(tmsTestCaseVersionService.duplicateDefaultVersion(duplicatedTestCase, originalVersion))
        .thenReturn(duplicatedVersion);
    when(tmsTestCaseMapper.convert(duplicatedTestCase, duplicatedVersion, null))
        .thenReturn(duplicatedTestCaseRS);

    var result = sut.duplicate(membershipDetails, user, duplicateRequest);

    assertNotNull(result);
    assertEquals(targetFolderId, result.getTestFolderId());
    assertNotNull(result.getTestCases());
    assertEquals(1, result.getTestCases().size());
    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
    verify(tmsTestFolderService).resolveTargetFolderId(projectId, targetFolderId, null);
    verify(tmsTestCaseRepository).save(duplicatedTestCase);
    verify(tmsTestCaseVersionService).duplicateDefaultVersion(duplicatedTestCase, originalVersion);
    verify(tmsTestCaseAttributeService, never()).duplicateTestCaseAttributes(any(), any());
  }

  @Test
  void duplicate_WithNonExistentTestCase_ShouldThrowNotFoundException() {
    var testCaseIds = List.of(999L);
    var duplicateRequest = BatchDuplicateTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(10L)
        .build();

    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(Collections.emptyList());

    assertThrows(ReportPortalException.class,
        () -> sut.duplicate(membershipDetails, user, duplicateRequest));
    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
    verify(tmsTestFolderService, never()).resolveTargetFolderId(any(Long.class), any(), any());
    verify(tmsTestCaseRepository, never()).save(any());
  }

  @Test
  void duplicate_WithMissingOriginalTestCase_ShouldThrowNotFoundException() {
    var testCaseIds = List.of(1L);
    var duplicateRequest = BatchDuplicateTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(10L)
        .build();

    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds))
        .thenReturn(List.of(1L));
    when(tmsTestFolderService.resolveTargetFolderId(projectId, 10L, null)).thenReturn(10L);
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L)).thenReturn(Optional.empty());

    assertThrows(ReportPortalException.class,
        () -> sut.duplicate(membershipDetails, user, duplicateRequest));
    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, testCaseIds);
    verify(tmsTestFolderService).resolveTargetFolderId(projectId, 10L, null);
    verify(tmsTestCaseRepository).findByProjectIdAndId(projectId, 1L);
    verify(tmsTestCaseRepository, never()).save(any());
  }

  @Test
  void duplicate_WithEmptyTestCaseIds_ShouldReturnEmptyList() {
    var emptyTestCaseIds = Collections.<Long>emptyList();
    var targetFolderId = 10L;
    var duplicateRequest = BatchDuplicateTestCasesRQ.builder()
        .testCaseIds(emptyTestCaseIds)
        .testFolderId(targetFolderId)
        .build();

    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, emptyTestCaseIds))
        .thenReturn(Collections.emptyList());
    when(tmsTestFolderService.resolveTargetFolderId(projectId, targetFolderId, null))
        .thenReturn(targetFolderId);

    var result = sut.duplicate(membershipDetails, user, duplicateRequest);

    assertNotNull(result);
    assertEquals(targetFolderId, result.getTestFolderId());
    assertNotNull(result.getTestCases());
    assertTrue(result.getTestCases().isEmpty());
    verify(tmsTestCaseRepository).findExistingIdsByProjectIdAndIds(projectId, emptyTestCaseIds);
    verify(tmsTestFolderService).resolveTargetFolderId(projectId, targetFolderId, null);
    verify(tmsTestCaseRepository, never()).save(any());
  }

  @Test
  void duplicateTestCase_WithUniqueNameGeneration_ShouldGenerateUniqueName() {
    var originalTestCase = new TmsTestCase();
    originalTestCase.setId(1L);
    originalTestCase.setName("Test Case");
    originalTestCase.setTestFolder(testFolder);

    var duplicatedTestCase = new TmsTestCase();
    duplicatedTestCase.setId(11L);
    duplicatedTestCase.setName("Test Case-copy");

    var originalVersion = new TmsTestCaseVersion();
    var duplicatedVersion = new TmsTestCaseVersion();

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase));
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion);
    when(tmsTestFolderService.getEntityById(projectId, testFolderId)).thenReturn(testFolder);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase, testFolder))
        .thenReturn(duplicatedTestCase);
    when(tmsTestCaseRepository.save(duplicatedTestCase)).thenReturn(duplicatedTestCase);
    when(tmsTestCaseVersionService.duplicateDefaultVersion(duplicatedTestCase, originalVersion))
        .thenReturn(duplicatedVersion);
    when(tmsTestCaseMapper.convert(duplicatedTestCase, duplicatedVersion, null)).thenReturn(testCaseRS);

    var result = sut.duplicateTestCase(membershipDetails, user, projectId, 1L, testFolderId);

    assertNotNull(result);
    verify(tmsTestCaseRepository).save(duplicatedTestCase);
  }

  @Test
  void duplicateTestCase_WithExistingName_ShouldGenerateIncrementalName() {
    var originalTestCase = new TmsTestCase();
    originalTestCase.setId(1L);
    originalTestCase.setName("Test Case");
    originalTestCase.setTestFolder(testFolder);

    var duplicatedTestCase = new TmsTestCase();
    duplicatedTestCase.setId(11L);

    var originalVersion = new TmsTestCaseVersion();
    var duplicatedVersion = new TmsTestCaseVersion();

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase));
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion);
    when(tmsTestFolderService.getEntityById(projectId, testFolderId)).thenReturn(testFolder);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase, testFolder))
        .thenReturn(duplicatedTestCase);
    when(tmsTestCaseRepository.save(duplicatedTestCase)).thenReturn(duplicatedTestCase);
    when(tmsTestCaseVersionService.duplicateDefaultVersion(duplicatedTestCase, originalVersion))
        .thenReturn(duplicatedVersion);
    when(tmsTestCaseMapper.convert(duplicatedTestCase, duplicatedVersion, null)).thenReturn(testCaseRS);

    var result = sut.duplicateTestCase(membershipDetails, user, projectId, 1L, testFolderId);

    assertNotNull(result);
    verify(tmsTestCaseRepository).save(duplicatedTestCase);
  }

  @Test
  void duplicateTestCases_WithAllSuccessful_ShouldReturnSuccessResult() {
    var testCaseIds = Arrays.asList(1L, 2L);

    var originalTestCase1 = new TmsTestCase();
    originalTestCase1.setId(1L);
    originalTestCase1.setName("Test Case 1");
    originalTestCase1.setTestFolder(testFolder);

    var duplicatedTestCase1 = new TmsTestCase();
    duplicatedTestCase1.setId(11L);
    duplicatedTestCase1.setName("Test Case 1-copy");

    var originalTestCase2 = new TmsTestCase();
    originalTestCase2.setId(2L);
    originalTestCase2.setName("Test Case 2");
    originalTestCase2.setTestFolder(testFolder);

    var duplicatedTestCase2 = new TmsTestCase();
    duplicatedTestCase2.setId(12L);
    duplicatedTestCase2.setName("Test Case 2-copy");

    var originalVersion = new TmsTestCaseVersion();
    var duplicatedVersion = new TmsTestCaseVersion();

    var expectedResult = new BatchTestCaseOperationResultRS();
    expectedResult.setSuccessTestCaseIds(Arrays.asList(11L, 12L));
    expectedResult.setErrors(Collections.emptyList());

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase1));
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 2L))
        .thenReturn(Optional.of(originalTestCase2));
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion);
    when(tmsTestCaseVersionService.getDefaultVersion(2L)).thenReturn(originalVersion);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase1, testFolder))
        .thenReturn(duplicatedTestCase1);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase2, testFolder))
        .thenReturn(duplicatedTestCase2);
    when(tmsTestCaseRepository.save(any(TmsTestCase.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    when(tmsTestCaseVersionService.duplicateDefaultVersion(
        any(TmsTestCase.class), eq(originalVersion))).thenReturn(duplicatedVersion);
    when(tmsTestCaseMapper.toBatchOperationResult(
        Arrays.asList(11L, 12L), Collections.emptyList())).thenReturn(expectedResult);

    var result = sut.duplicateTestCases(membershipDetails, user, testCaseIds);

    assertNotNull(result);
    assertEquals(2, result.getSuccessTestCaseIds().size());
    assertTrue(result.getErrors().isEmpty());
    verify(tmsTestCaseRepository, times(2)).save(any(TmsTestCase.class));
    verify(tmsTestCaseMapper)
        .toBatchOperationResult(Arrays.asList(11L, 12L), Collections.emptyList());
  }

  @Test
  void duplicateTestCases_WithSomeFailures_FailsWholeRequest() {
    var testCaseIds = Arrays.asList(1L, 2L);

    var originalTestCase1 = new TmsTestCase();
    originalTestCase1.setId(1L);
    originalTestCase1.setName("Test Case 1");
    originalTestCase1.setTestFolder(testFolder);

    var duplicatedTestCase1 = new TmsTestCase();
    duplicatedTestCase1.setId(11L);
    duplicatedTestCase1.setName("Test Case 1-copy");

    var originalVersion = new TmsTestCaseVersion();

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase1));
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 2L))
        .thenReturn(Optional.empty());
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase1, testFolder))
        .thenReturn(duplicatedTestCase1);
    when(tmsTestCaseRepository.save(duplicatedTestCase1)).thenReturn(duplicatedTestCase1);

    assertThrows(ReportPortalException.class,
        () -> sut.duplicateTestCases(membershipDetails, user, testCaseIds));

    verify(tmsTestCaseMapper, never()).toBatchOperationResult(anyList(), anyList());
  }

  @Test
  void duplicateTestCases_WithAttributes_ShouldDuplicateAttributes() {
    var testCaseIds = List.of(1L);

    var originalTestCase = new TmsTestCase();
    originalTestCase.setId(1L);
    originalTestCase.setName("Test Case");
    originalTestCase.setTestFolder(testFolder);
    originalTestCase.setAttributes(Set.of(
        new com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseAttribute()));

    var duplicatedTestCase = new TmsTestCase();
    duplicatedTestCase.setId(11L);
    duplicatedTestCase.setName("Test Case-copy");

    var originalVersion = new TmsTestCaseVersion();
    var duplicatedVersion = new TmsTestCaseVersion();

    var expectedResult = new BatchTestCaseOperationResultRS();
    expectedResult.setSuccessTestCaseIds(List.of(11L));
    expectedResult.setErrors(Collections.emptyList());

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase));
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase, testFolder))
        .thenReturn(duplicatedTestCase);
    when(tmsTestCaseRepository.save(duplicatedTestCase)).thenReturn(duplicatedTestCase);
    when(tmsTestCaseVersionService.duplicateDefaultVersion(duplicatedTestCase, originalVersion))
        .thenReturn(duplicatedVersion);
    when(tmsTestCaseMapper.toBatchOperationResult(List.of(11L), Collections.emptyList()))
        .thenReturn(expectedResult);

    var result = sut.duplicateTestCases(membershipDetails, user, testCaseIds);

    assertNotNull(result);
    verify(tmsTestCaseAttributeService)
        .duplicateTestCaseAttributes(originalTestCase, duplicatedTestCase);
    verify(tmsTestCaseMapper)
        .toBatchOperationResult(List.of(11L), Collections.emptyList());
  }

  @Test
  void existsById_WhenTestCaseExists_ShouldReturnTrue() {
    when(tmsTestCaseRepository.existsByIdAndProjectId(testCaseId, projectId)).thenReturn(true);

    assertTrue(sut.existsById(projectId, testCaseId));
    verify(tmsTestCaseRepository).existsByIdAndProjectId(testCaseId, projectId);
  }

  @Test
  void existsById_WhenTestCaseDoesNotExist_ShouldReturnFalse() {
    when(tmsTestCaseRepository.existsByIdAndProjectId(testCaseId, projectId)).thenReturn(false);

    assertFalse(sut.existsById(projectId, testCaseId));
    verify(tmsTestCaseRepository).existsByIdAndProjectId(testCaseId, projectId);
  }

  @Test
  void getReadyTestCaseIds_WithNullOrEmptyList_ShouldReturnEmptyWithoutQuerying() {
    assertTrue(sut.getReadyTestCaseIds(projectId, null).isEmpty());
    assertTrue(sut.getReadyTestCaseIds(projectId, Collections.emptyList()).isEmpty());

    verify(tmsTestCaseRepository, never()).findIdsByProjectIdAndIdsAndStatus(any(), any(), any());
  }

  @Test
  void getReadyTestCaseIds_ShouldReturnOnlyReadyIdsFromRepository() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    when(tmsTestCaseRepository.findIdsByProjectIdAndIdsAndStatus(projectId, testCaseIds, TmsTestCaseStatus.READY))
        .thenReturn(Arrays.asList(1L, 3L));

    assertEquals(Arrays.asList(1L, 3L), sut.getReadyTestCaseIds(projectId, testCaseIds));
  }

  @Test
  void getExistingTestCaseIds_WithNullList_ShouldReturnEmptyList() {
    var result = sut.getExistingTestCaseIds(projectId, null);

    assertNotNull(result);
    assertTrue(result.isEmpty());
    verify(tmsTestCaseRepository, never()).findExistingTestCaseIds(any(), any());
  }

  @Test
  void getExistingTestCaseIds_WithEmptyList_ShouldReturnEmptyList() {
    var result = sut.getExistingTestCaseIds(projectId, Collections.emptyList());

    assertNotNull(result);
    assertTrue(result.isEmpty());
    verify(tmsTestCaseRepository, never()).findExistingTestCaseIds(any(), any());
  }

  @Test
  void getExistingTestCaseIds_WithAllExistingIds_ShouldReturnAllIds() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    when(tmsTestCaseRepository.findExistingTestCaseIds(projectId, testCaseIds))
        .thenReturn(Arrays.asList(1L, 2L, 3L));

    var result = sut.getExistingTestCaseIds(projectId, testCaseIds);

    assertNotNull(result);
    assertEquals(3, result.size());
    verify(tmsTestCaseRepository).findExistingTestCaseIds(projectId, testCaseIds);
  }

  @Test
  void getExistingTestCaseIds_WithSomeExistingIds_ShouldReturnOnlyExistingIds() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L, 4L);
    when(tmsTestCaseRepository.findExistingTestCaseIds(projectId, testCaseIds))
        .thenReturn(Arrays.asList(1L, 3L));

    var result = sut.getExistingTestCaseIds(projectId, testCaseIds);

    assertNotNull(result);
    assertEquals(2, result.size());
    assertTrue(result.contains(1L));
    assertTrue(result.contains(3L));
    assertFalse(result.contains(2L));
    assertFalse(result.contains(4L));
    verify(tmsTestCaseRepository).findExistingTestCaseIds(projectId, testCaseIds);
  }

  @Test
  void getExistingTestCaseIds_WithNoExistingIds_ShouldReturnEmptyList() {
    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    when(tmsTestCaseRepository.findExistingTestCaseIds(projectId, testCaseIds))
        .thenReturn(Collections.emptyList());

    var result = sut.getExistingTestCaseIds(projectId, testCaseIds);

    assertNotNull(result);
    assertTrue(result.isEmpty());
    verify(tmsTestCaseRepository).findExistingTestCaseIds(projectId, testCaseIds);
  }

  @Test
  void getExistingTestCaseIds_WithSingleId_ShouldReturnCorrectResult() {
    var testCaseIds = List.of(1L);
    when(tmsTestCaseRepository.findExistingTestCaseIds(projectId, testCaseIds))
        .thenReturn(List.of(1L));

    var result = sut.getExistingTestCaseIds(projectId, testCaseIds);

    assertNotNull(result);
    assertEquals(1, result.size());
    assertEquals(1L, result.getFirst());
    verify(tmsTestCaseRepository).findExistingTestCaseIds(projectId, testCaseIds);
  }

  @Test
  void duplicateTestCases_WithTargetFolder_Success() {
    var testCaseIds = List.of(1L, 2L);
    var targetFolder = new TmsTestFolder();
    targetFolder.setId(10L);
    targetFolder.setName("Target Folder");

    var originalTestCase1 = new TmsTestCase();
    originalTestCase1.setId(1L);
    originalTestCase1.setName("Test Case 1");
    originalTestCase1.setTestFolder(testFolder);

    var originalTestCase2 = new TmsTestCase();
    originalTestCase2.setId(2L);
    originalTestCase2.setName("Test Case 2");
    originalTestCase2.setTestFolder(testFolder);

    var duplicatedTestCase1 = new TmsTestCase();
    duplicatedTestCase1.setId(11L);
    duplicatedTestCase1.setName("Test Case 1-copy");

    var duplicatedTestCase2 = new TmsTestCase();
    duplicatedTestCase2.setId(12L);
    duplicatedTestCase2.setName("Test Case 2-copy");

    var originalVersion1 = new TmsTestCaseVersion();
    originalVersion1.setId(1L);
    var originalVersion2 = new TmsTestCaseVersion();
    originalVersion2.setId(2L);
    var duplicatedVersion1 = new TmsTestCaseVersion();
    duplicatedVersion1.setId(11L);
    var duplicatedVersion2 = new TmsTestCaseVersion();
    duplicatedVersion2.setId(12L);

    var expectedResult = new BatchTestCaseOperationResultRS();
    expectedResult.setSuccessTestCaseIds(Arrays.asList(11L, 12L));
    expectedResult.setErrors(Collections.emptyList());

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase1));
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 2L))
        .thenReturn(Optional.of(originalTestCase2));
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion1);
    when(tmsTestCaseVersionService.getDefaultVersion(2L)).thenReturn(originalVersion2);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase1, targetFolder))
        .thenReturn(duplicatedTestCase1);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase2, targetFolder))
        .thenReturn(duplicatedTestCase2);
    when(tmsTestCaseRepository.save(duplicatedTestCase1)).thenReturn(duplicatedTestCase1);
    when(tmsTestCaseRepository.save(duplicatedTestCase2)).thenReturn(duplicatedTestCase2);
    when(tmsTestCaseVersionService.duplicateDefaultVersion(duplicatedTestCase1, originalVersion1))
        .thenReturn(duplicatedVersion1);
    when(tmsTestCaseVersionService.duplicateDefaultVersion(duplicatedTestCase2, originalVersion2))
        .thenReturn(duplicatedVersion2);
    when(tmsTestCaseMapper.toBatchOperationResult(
        Arrays.asList(11L, 12L), Collections.emptyList())).thenReturn(expectedResult);

    var result = sut.duplicateTestCases(membershipDetails, user, targetFolder, testCaseIds);

    assertNotNull(result);
    assertEquals(2, result.getSuccessTestCaseIds().size());
    assertEquals(11L, result.getSuccessTestCaseIds().get(0));
    assertEquals(12L, result.getSuccessTestCaseIds().get(1));
    assertTrue(result.getErrors().isEmpty());
    verify(tmsTestCaseRepository).findByProjectIdAndId(projectId, 1L);
    verify(tmsTestCaseRepository).findByProjectIdAndId(projectId, 2L);
    verify(tmsTestCaseVersionService).getDefaultVersion(1L);
    verify(tmsTestCaseVersionService).getDefaultVersion(2L);
    verify(tmsTestCaseMapper).duplicateTestCase(originalTestCase1, targetFolder);
    verify(tmsTestCaseMapper).duplicateTestCase(originalTestCase2, targetFolder);
    verify(tmsTestCaseRepository).save(duplicatedTestCase1);
    verify(tmsTestCaseRepository).save(duplicatedTestCase2);
    verify(tmsTestCaseVersionService).duplicateDefaultVersion(duplicatedTestCase1,
        originalVersion1);
    verify(tmsTestCaseVersionService).duplicateDefaultVersion(duplicatedTestCase2,
        originalVersion2);
    verify(tmsTestCaseMapper).toBatchOperationResult(
        Arrays.asList(11L, 12L), Collections.emptyList());
  }

  @Test
  void duplicateTestCases_WithTargetFolder_WithAttributes_Success() {
    var testCaseIds = List.of(1L);
    var targetFolder = new TmsTestFolder();
    targetFolder.setId(10L);
    targetFolder.setName("Target Folder");

    var originalTestCase = new TmsTestCase();
    originalTestCase.setId(1L);
    originalTestCase.setName("Test Case with Attributes");
    originalTestCase.setTestFolder(testFolder);
    originalTestCase.setAttributes(Set.of(
        new com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseAttribute()));

    var duplicatedTestCase = new TmsTestCase();
    duplicatedTestCase.setId(11L);
    duplicatedTestCase.setName("Test Case with Attributes-copy");

    var originalVersion = new TmsTestCaseVersion();
    var duplicatedVersion = new TmsTestCaseVersion();

    var expectedResult = new BatchTestCaseOperationResultRS();
    expectedResult.setSuccessTestCaseIds(List.of(11L));
    expectedResult.setErrors(Collections.emptyList());

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase));
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase, targetFolder))
        .thenReturn(duplicatedTestCase);
    when(tmsTestCaseRepository.save(duplicatedTestCase)).thenReturn(duplicatedTestCase);
    when(tmsTestCaseVersionService.duplicateDefaultVersion(duplicatedTestCase, originalVersion))
        .thenReturn(duplicatedVersion);
    when(tmsTestCaseMapper.toBatchOperationResult(List.of(11L), Collections.emptyList()))
        .thenReturn(expectedResult);

    var result = sut.duplicateTestCases(membershipDetails, user, targetFolder, testCaseIds);

    assertNotNull(result);
    assertEquals(1, result.getSuccessTestCaseIds().size());
    assertEquals(11L, result.getSuccessTestCaseIds().get(0));
    verify(tmsTestCaseAttributeService)
        .duplicateTestCaseAttributes(originalTestCase, duplicatedTestCase);
    verify(tmsTestCaseMapper).toBatchOperationResult(List.of(11L), Collections.emptyList());
  }

  @Test
  void duplicateTestCases_WithTargetFolder_WithEmptyAttributes_ShouldNotDuplicateAttributes() {
    var testCaseIds = List.of(1L);
    var targetFolder = new TmsTestFolder();
    targetFolder.setId(10L);
    targetFolder.setName("Target Folder");

    var originalTestCase = new TmsTestCase();
    originalTestCase.setId(1L);
    originalTestCase.setName("Test Case without Attributes");
    originalTestCase.setTestFolder(testFolder);
    originalTestCase.setAttributes(Set.of());

    var duplicatedTestCase = new TmsTestCase();
    duplicatedTestCase.setId(11L);
    duplicatedTestCase.setName("Test Case without Attributes-copy");

    var originalVersion = new TmsTestCaseVersion();
    var duplicatedVersion = new TmsTestCaseVersion();

    var expectedResult = new BatchTestCaseOperationResultRS();
    expectedResult.setSuccessTestCaseIds(List.of(11L));
    expectedResult.setErrors(Collections.emptyList());

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase));
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase, targetFolder))
        .thenReturn(duplicatedTestCase);
    when(tmsTestCaseRepository.save(duplicatedTestCase)).thenReturn(duplicatedTestCase);
    when(tmsTestCaseVersionService.duplicateDefaultVersion(duplicatedTestCase, originalVersion))
        .thenReturn(duplicatedVersion);
    when(tmsTestCaseMapper.toBatchOperationResult(List.of(11L), Collections.emptyList()))
        .thenReturn(expectedResult);

    var result = sut.duplicateTestCases(membershipDetails, user, targetFolder, testCaseIds);

    assertNotNull(result);
    assertEquals(1, result.getSuccessTestCaseIds().size());
    verify(tmsTestCaseAttributeService, never()).duplicateTestCaseAttributes(any(), any());
    verify(tmsTestCaseMapper).toBatchOperationResult(List.of(11L), Collections.emptyList());
  }

  @Test
  void duplicateTestCases_WithTargetFolder_NonExistentTestCase_ThrowsNotFound() {
    var testCaseIds = List.of(999L);
    var targetFolder = new TmsTestFolder();
    targetFolder.setId(10L);

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 999L))
        .thenReturn(Optional.empty());

    assertThrows(ReportPortalException.class,
        () -> sut.duplicateTestCases(membershipDetails, user, targetFolder, testCaseIds));

    verify(tmsTestCaseRepository, never()).save(any());
    verify(tmsTestCaseMapper, never()).toBatchOperationResult(anyList(), anyList());
  }

  @Test
  void duplicateTestCases_WithTargetFolder_PartialFailure_StopsAtFirstFailure() {
    var testCaseIds = Arrays.asList(1L, 999L, 2L);
    var targetFolder = new TmsTestFolder();
    targetFolder.setId(10L);
    targetFolder.setName("Target Folder");

    var originalTestCase1 = new TmsTestCase();
    originalTestCase1.setId(1L);
    originalTestCase1.setName("Test Case 1");
    originalTestCase1.setTestFolder(testFolder);

    var duplicatedTestCase1 = new TmsTestCase();
    duplicatedTestCase1.setId(11L);
    duplicatedTestCase1.setName("Test Case 1-copy");

    var originalVersion1 = new TmsTestCaseVersion();

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase1));
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 999L))
        .thenReturn(Optional.empty());
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion1);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase1, targetFolder))
        .thenReturn(duplicatedTestCase1);
    when(tmsTestCaseRepository.save(duplicatedTestCase1)).thenReturn(duplicatedTestCase1);

    assertThrows(ReportPortalException.class,
        () -> sut.duplicateTestCases(membershipDetails, user, targetFolder, testCaseIds));

    verify(tmsTestCaseRepository, never()).findByProjectIdAndId(projectId, 2L);
    verify(tmsTestCaseMapper, never()).toBatchOperationResult(anyList(), anyList());
  }

  @Test
  void duplicateTestCases_WithTargetFolder_WithNameConflict_GeneratesUniqueName() {
    var testCaseIds = List.of(1L);
    var targetFolder = new TmsTestFolder();
    targetFolder.setId(10L);

    var originalTestCase = new TmsTestCase();
    originalTestCase.setId(1L);
    originalTestCase.setName("Existing Name");
    originalTestCase.setTestFolder(testFolder);

    var duplicatedTestCase = new TmsTestCase();
    duplicatedTestCase.setId(11L);
    duplicatedTestCase.setName("Existing Name-copy");

    var originalVersion = new TmsTestCaseVersion();
    var duplicatedVersion = new TmsTestCaseVersion();

    var expectedResult = new BatchTestCaseOperationResultRS();
    expectedResult.setSuccessTestCaseIds(List.of(11L));
    expectedResult.setErrors(Collections.emptyList());

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase));
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase, targetFolder))
        .thenReturn(duplicatedTestCase);
    when(tmsTestCaseRepository.save(duplicatedTestCase)).thenReturn(duplicatedTestCase);
    when(tmsTestCaseVersionService.duplicateDefaultVersion(duplicatedTestCase, originalVersion))
        .thenReturn(duplicatedVersion);
    when(tmsTestCaseMapper.toBatchOperationResult(List.of(11L), Collections.emptyList()))
        .thenReturn(expectedResult);

    var result = sut.duplicateTestCases(membershipDetails, user, targetFolder, testCaseIds);

    assertNotNull(result);
    assertEquals(1, result.getSuccessTestCaseIds().size());
    verify(tmsTestCaseRepository).save(duplicatedTestCase);
  }

  @Test
  void duplicateTestCases_WithTargetFolder_EmptyList_ShouldReturnEmptyResult() {
    var emptyTestCaseIds = Collections.<Long>emptyList();
    var targetFolder = new TmsTestFolder();
    targetFolder.setId(10L);

    var expectedResult = new BatchTestCaseOperationResultRS();
    expectedResult.setSuccessTestCaseIds(Collections.emptyList());
    expectedResult.setErrors(Collections.emptyList());

    when(tmsTestCaseMapper.toBatchOperationResult(
        Collections.emptyList(), Collections.emptyList())).thenReturn(expectedResult);

    var result = sut.duplicateTestCases(membershipDetails, user, targetFolder, emptyTestCaseIds);

    assertNotNull(result);
    assertTrue(result.getSuccessTestCaseIds().isEmpty());
    assertTrue(result.getErrors().isEmpty());
    verify(tmsTestCaseRepository, never()).findByProjectIdAndId(any(Long.class), any(Long.class));
    verify(tmsTestCaseRepository, never()).save(any());
    verify(tmsTestCaseMapper).toBatchOperationResult(
        Collections.emptyList(), Collections.emptyList());
  }

  @Test
  void duplicateTestCases_WithTargetFolder_AllFail_ThrowsOnFirst() {
    var testCaseIds = Arrays.asList(998L, 999L);
    var targetFolder = new TmsTestFolder();
    targetFolder.setId(10L);

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 998L))
        .thenReturn(Optional.empty());

    assertThrows(ReportPortalException.class,
        () -> sut.duplicateTestCases(membershipDetails, user, targetFolder, testCaseIds));

    verify(tmsTestCaseRepository).findByProjectIdAndId(projectId, 998L);
    verify(tmsTestCaseRepository, never()).findByProjectIdAndId(projectId, 999L);
    verify(tmsTestCaseRepository, never()).save(any());
    verify(tmsTestCaseMapper, never()).toBatchOperationResult(anyList(), anyList());
  }

  @Test
  void duplicateTestCases_WithTargetFolder_SaveException_Propagates() {
    var testCaseIds = List.of(1L);
    var targetFolder = new TmsTestFolder();
    targetFolder.setId(10L);

    var originalTestCase = new TmsTestCase();
    originalTestCase.setId(1L);
    originalTestCase.setName("Test Case");
    originalTestCase.setTestFolder(testFolder);

    var duplicatedTestCase = new TmsTestCase();
    duplicatedTestCase.setId(11L);
    duplicatedTestCase.setName("Test Case-copy");

    var originalVersion = new TmsTestCaseVersion();

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase));
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase, targetFolder))
        .thenReturn(duplicatedTestCase);
    when(tmsTestCaseRepository.save(duplicatedTestCase))
        .thenThrow(new RuntimeException("Database error"));

    assertThrows(RuntimeException.class,
        () -> sut.duplicateTestCases(membershipDetails, user, targetFolder, testCaseIds));

    verify(tmsTestCaseRepository).save(duplicatedTestCase);
    verify(tmsTestCaseVersionService, never()).duplicateDefaultVersion(any(), any());
    verify(tmsTestCaseMapper, never()).toBatchOperationResult(anyList(), anyList());
  }

  @Test
  void duplicateTestCases_WithTargetFolder_VersionDuplicationException_Propagates() {
    var testCaseIds = List.of(1L);
    var targetFolder = new TmsTestFolder();
    targetFolder.setId(10L);

    var originalTestCase = new TmsTestCase();
    originalTestCase.setId(1L);
    originalTestCase.setName("Test Case");
    originalTestCase.setTestFolder(testFolder);

    var duplicatedTestCase = new TmsTestCase();
    duplicatedTestCase.setId(11L);
    duplicatedTestCase.setName("Test Case-copy");

    var originalVersion = new TmsTestCaseVersion();

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase));
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase, targetFolder))
        .thenReturn(duplicatedTestCase);
    when(tmsTestCaseRepository.save(duplicatedTestCase)).thenReturn(duplicatedTestCase);
    when(tmsTestCaseVersionService.duplicateDefaultVersion(duplicatedTestCase, originalVersion))
        .thenThrow(new RuntimeException("Version duplication failed"));

    assertThrows(RuntimeException.class,
        () -> sut.duplicateTestCases(membershipDetails, user, targetFolder, testCaseIds));

    verify(tmsTestCaseRepository).save(duplicatedTestCase);
    verify(tmsTestCaseVersionService).duplicateDefaultVersion(duplicatedTestCase, originalVersion);
    verify(tmsTestCaseMapper, never()).toBatchOperationResult(anyList(), anyList());
  }

  @Test
  void duplicateTestCases_WithTargetFolder_AttributeDuplicationException_Propagates() {
    var testCaseIds = List.of(1L);
    var targetFolder = new TmsTestFolder();
    targetFolder.setId(10L);

    var originalTestCase = new TmsTestCase();
    originalTestCase.setId(1L);
    originalTestCase.setName("Test Case with Attributes");
    originalTestCase.setTestFolder(testFolder);
    originalTestCase.setAttributes(Set.of(
        new com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseAttribute()));

    var duplicatedTestCase = new TmsTestCase();
    duplicatedTestCase.setId(11L);
    duplicatedTestCase.setName("Test Case with Attributes-copy");

    var originalVersion = new TmsTestCaseVersion();
    var duplicatedVersion = new TmsTestCaseVersion();

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase));
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase, targetFolder))
        .thenReturn(duplicatedTestCase);
    when(tmsTestCaseRepository.save(duplicatedTestCase)).thenReturn(duplicatedTestCase);
    when(tmsTestCaseVersionService.duplicateDefaultVersion(duplicatedTestCase, originalVersion))
        .thenReturn(duplicatedVersion);
    doThrow(new RuntimeException("Attribute duplication failed"))
        .when(tmsTestCaseAttributeService)
        .duplicateTestCaseAttributes(originalTestCase, duplicatedTestCase);

    assertThrows(RuntimeException.class,
        () -> sut.duplicateTestCases(membershipDetails, user, targetFolder, testCaseIds));

    verify(tmsTestCaseRepository).save(duplicatedTestCase);
    verify(tmsTestCaseVersionService).duplicateDefaultVersion(duplicatedTestCase, originalVersion);
    verify(tmsTestCaseAttributeService)
        .duplicateTestCaseAttributes(originalTestCase, duplicatedTestCase);
    verify(tmsTestCaseMapper, never()).toBatchOperationResult(anyList(), anyList());
  }

  @Test
  void duplicateTestCases_WithTargetFolder_MultipleNameConflicts_GeneratesIncrementalNames() {
    var testCaseIds = List.of(1L);
    var targetFolder = new TmsTestFolder();
    targetFolder.setId(10L);

    var originalTestCase = new TmsTestCase();
    originalTestCase.setId(1L);
    originalTestCase.setName("Popular Name");
    originalTestCase.setTestFolder(testFolder);

    var duplicatedTestCase = new TmsTestCase();
    duplicatedTestCase.setId(11L);
    duplicatedTestCase.setName("Popular Name-copy");

    var originalVersion = new TmsTestCaseVersion();
    var duplicatedVersion = new TmsTestCaseVersion();

    var expectedResult = new BatchTestCaseOperationResultRS();
    expectedResult.setSuccessTestCaseIds(List.of(11L));
    expectedResult.setErrors(Collections.emptyList());

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase));
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase, targetFolder))
        .thenReturn(duplicatedTestCase);
    when(tmsTestCaseRepository.save(duplicatedTestCase)).thenReturn(duplicatedTestCase);
    when(tmsTestCaseVersionService.duplicateDefaultVersion(duplicatedTestCase, originalVersion))
        .thenReturn(duplicatedVersion);
    when(tmsTestCaseMapper.toBatchOperationResult(List.of(11L), Collections.emptyList()))
        .thenReturn(expectedResult);

    var result = sut.duplicateTestCases(membershipDetails, user, targetFolder, testCaseIds);

    assertNotNull(result);
    assertEquals(1, result.getSuccessTestCaseIds().size());
  }

  @Test
  void duplicateTestCases_WithTargetFolder_NullAttributes_ShouldNotDuplicateAttributes() {
    var testCaseIds = List.of(1L);
    var targetFolder = new TmsTestFolder();
    targetFolder.setId(10L);

    var originalTestCase = new TmsTestCase();
    originalTestCase.setId(1L);
    originalTestCase.setName("Test Case");
    originalTestCase.setTestFolder(testFolder);
    originalTestCase.setAttributes(null);

    var duplicatedTestCase = new TmsTestCase();
    duplicatedTestCase.setId(11L);
    duplicatedTestCase.setName("Test Case-copy");

    var originalVersion = new TmsTestCaseVersion();
    var duplicatedVersion = new TmsTestCaseVersion();

    var expectedResult = new BatchTestCaseOperationResultRS();
    expectedResult.setSuccessTestCaseIds(List.of(11L));
    expectedResult.setErrors(Collections.emptyList());

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase));
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase, targetFolder))
        .thenReturn(duplicatedTestCase);
    when(tmsTestCaseRepository.save(duplicatedTestCase)).thenReturn(duplicatedTestCase);
    when(tmsTestCaseVersionService.duplicateDefaultVersion(duplicatedTestCase, originalVersion))
        .thenReturn(duplicatedVersion);
    when(tmsTestCaseMapper.toBatchOperationResult(List.of(11L), Collections.emptyList()))
        .thenReturn(expectedResult);

    var result = sut.duplicateTestCases(membershipDetails, user, targetFolder, testCaseIds);

    assertNotNull(result);
    assertEquals(1, result.getSuccessTestCaseIds().size());
    verify(tmsTestCaseAttributeService, never()).duplicateTestCaseAttributes(any(), any());
    verify(tmsTestCaseMapper).toBatchOperationResult(List.of(11L), Collections.emptyList());
  }

  @Test
  void duplicateTestCases_WithTargetFolder_SingleTestCase_Success() {
    var testCaseIds = List.of(1L);
    var targetFolder = new TmsTestFolder();
    targetFolder.setId(10L);

    var originalTestCase = new TmsTestCase();
    originalTestCase.setId(1L);
    originalTestCase.setName("Single Test Case");
    originalTestCase.setTestFolder(testFolder);

    var duplicatedTestCase = new TmsTestCase();
    duplicatedTestCase.setId(11L);
    duplicatedTestCase.setName("Single Test Case-copy");

    var originalVersion = new TmsTestCaseVersion();
    var duplicatedVersion = new TmsTestCaseVersion();

    var expectedResult = new BatchTestCaseOperationResultRS();
    expectedResult.setSuccessTestCaseIds(List.of(11L));
    expectedResult.setErrors(Collections.emptyList());

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, 1L))
        .thenReturn(Optional.of(originalTestCase));
    when(tmsTestCaseVersionService.getDefaultVersion(1L)).thenReturn(originalVersion);
    when(tmsTestCaseMapper.duplicateTestCase(originalTestCase, targetFolder))
        .thenReturn(duplicatedTestCase);
    when(tmsTestCaseRepository.save(duplicatedTestCase)).thenReturn(duplicatedTestCase);
    when(tmsTestCaseVersionService.duplicateDefaultVersion(duplicatedTestCase, originalVersion))
        .thenReturn(duplicatedVersion);
    when(tmsTestCaseMapper.toBatchOperationResult(List.of(11L), Collections.emptyList()))
        .thenReturn(expectedResult);

    var result = sut.duplicateTestCases(membershipDetails, user, targetFolder, testCaseIds);

    assertNotNull(result);
    assertEquals(1, result.getSuccessTestCaseIds().size());
    assertEquals(11L, result.getSuccessTestCaseIds().getFirst());
    assertTrue(result.getErrors().isEmpty());
    verify(tmsTestCaseRepository).findByProjectIdAndId(projectId, 1L);
    verify(tmsTestCaseRepository).save(duplicatedTestCase);
    verify(tmsTestCaseVersionService).duplicateDefaultVersion(duplicatedTestCase, originalVersion);
    verify(tmsTestCaseMapper).toBatchOperationResult(List.of(11L), Collections.emptyList());
  }

  @Test
  void getTestCasesInTestPlan_WithMultipleTestCases_ShouldReturnPagedResults() {
    var testCaseIds = Arrays.asList(testCaseId1, testCaseId2);
    var testCaseIdsPage = new PageImpl<>(testCaseIds, pageable, 2);
    var testCases = Arrays.asList(testCase1, testCase2);
    var versions = Map.of(testCaseId1, version1, testCaseId2, version2);
    var executions = Map.of(testCaseId1, execution1, testCaseId2, execution2);
    var launches = Map.of(1001L, launch1, 1002L, launch2);

    when(tmsTestCaseFilterableRepository.findIdsByFilter(any(Filter.class), eq(pageable)))
        .thenReturn(testCaseIdsPage);
    when(tmsTestCaseRepository.findByProjectIdAndIds(projectId, testCaseIds)).thenReturn(testCases);
    when(tmsTestCaseVersionService.getDefaultVersions(testCaseIds)).thenReturn(versions);
    when(tmsTestCaseExecutionService.findLastExecutionsByTestCaseIdsAndTestPlanId(
        testCaseIds, testPlanId)).thenReturn(executions);
    when(tmsManualLaunchService.getEntitiesByIds(eq(projectId), anyList())).thenReturn(launches);
    when(tmsTestCaseMapper.convertToTestCaseInTestPlanRS(testCase1, version1, execution1, launch1))
        .thenReturn(testCaseInPlanRS1);
    when(tmsTestCaseMapper.convertToTestCaseInTestPlanRS(testCase2, version2, execution2, launch2))
        .thenReturn(testCaseInPlanRS2);

    var result = sut.getTestCasesInTestPlan(projectId, testPlanId, filter, pageable);

    assertNotNull(result);
    assertEquals(2, result.getContent().size());
    assertEquals(2, result.getPage().getTotalElements());
    verify(tmsTestCaseFilterableRepository).findIdsByFilter(any(Filter.class), eq(pageable));
    verify(tmsTestCaseExecutionService).findLastExecutionsByTestCaseIdsAndTestPlanId(
        testCaseIds, testPlanId);
    verify(tmsManualLaunchService).getEntitiesByIds(eq(projectId), anyList());
  }

  @Test
  void getTestCasesInTestPlan_CallerSuppliedProjectAndPlanIds_AreReplacedByServerValues() {
    var callerFilter = Filter.builder()
        .withTarget(TmsTestCase.class)
        .withCondition(new FilterCondition(Condition.EQUALS, false, "999", "projectId"))
        .withCondition(new FilterCondition(Condition.EQUALS, false, "777", "testPlanId"))
        .withCondition(new FilterCondition(Condition.CONTAINS, false, "password", "name"))
        .build();
    when(tmsTestCaseFilterableRepository.findIdsByFilter(any(Filter.class), eq(pageable)))
        .thenReturn(new PageImpl<Long>(Collections.emptyList(), pageable, 0));

    sut.getTestCasesInTestPlan(projectId, testPlanId, callerFilter, pageable);

    var captor = ArgumentCaptor.forClass(Filter.class);
    verify(tmsTestCaseFilterableRepository).findIdsByFilter(captor.capture(), eq(pageable));
    var conditions = captor.getValue().getFilterConditions().stream()
        .map(FilterCondition.class::cast)
        .toList();
    assertEquals(List.of(String.valueOf(projectId)), conditions.stream()
        .filter(c -> "projectId".equals(c.getSearchCriteria()))
        .map(FilterCondition::getValue)
        .toList());
    assertEquals(List.of(String.valueOf(testPlanId)), conditions.stream()
        .filter(c -> "testPlanId".equals(c.getSearchCriteria()))
        .map(FilterCondition::getValue)
        .toList());
    assertTrue(conditions.stream().anyMatch(c -> "name".equals(c.getSearchCriteria())));
  }

  @Test
  void getTestCasesInTestPlan_WithEmptyResults_ShouldReturnEmptyPage() {
    var emptyPage = new PageImpl<Long>(Collections.emptyList(), pageable, 0);

    when(tmsTestCaseFilterableRepository.findIdsByFilter(any(Filter.class), eq(pageable)))
        .thenReturn(emptyPage);

    var result = sut.getTestCasesInTestPlan(projectId, testPlanId, filter, pageable);

    assertNotNull(result);
    assertTrue(result.getContent().isEmpty());
    assertEquals(0, result.getPage().getTotalElements());
    verify(tmsTestCaseFilterableRepository).findIdsByFilter(any(Filter.class), eq(pageable));
    verifyNoInteractions(tmsTestCaseExecutionService);
    verifyNoInteractions(tmsManualLaunchService);
  }

  @Test
  void getTestCaseInTestPlan_WithValidIds_ShouldReturnTestCaseWithAllExecutions() {
    var execution3 = new TmsTestCaseExecution();
    execution3.setId(103L);
    execution3.setTestCaseId(testCaseId1);
    execution3.setLaunchId(1003L);

    var launch3 = new Launch();
    launch3.setId(1003L);
    launch3.setName("Launch 3");

    var allExecutions = Arrays.asList(execution1, execution2, execution3);
    var testCaseIdsInPlan = List.of(testCaseId1);
    var launches = Map.of(1001L, launch1, 1002L, launch2, 1003L, launch3);

    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId1))
        .thenReturn(Optional.of(testCase1));
    when(tmsTestPlanTestCaseRepository.findTestCaseIdsByTestPlanId(testPlanId))
        .thenReturn(testCaseIdsInPlan);
    when(tmsTestCaseVersionService.getDefaultVersion(testCaseId1)).thenReturn(version1);
    when(tmsTestCaseExecutionService.findByTestCaseIdAndTestPlanId(testCaseId1, testPlanId))
        .thenReturn(allExecutions);
    when(tmsManualLaunchService.getEntitiesByIds(
        projectId, Arrays.asList(1001L, 1002L, 1003L))).thenReturn(launches);
    when(tmsTestCaseMapper.convertToTestCaseInTestPlanRS(
        testCase1, version1, execution1, allExecutions, launches)).thenReturn(testCaseInPlanRS1);

    var result = sut.getTestCaseInTestPlan(projectId, testPlanId, testCaseId1);

    assertNotNull(result);
    assertEquals(testCaseInPlanRS1, result);
    verify(tmsTestCaseRepository).findByProjectIdAndId(projectId, testCaseId1);
    verify(tmsTestCaseExecutionService).findByTestCaseIdAndTestPlanId(testCaseId1, testPlanId);
    verify(tmsManualLaunchService).getEntitiesByIds(
        projectId, Arrays.asList(1001L, 1002L, 1003L));
    verify(tmsTestCaseMapper).convertToTestCaseInTestPlanRS(
        testCase1, version1, execution1, allExecutions, launches);
  }

  @Test
  void getTestCaseInTestPlan_WhenTestCaseNotFound_ShouldThrowException() {
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId1))
        .thenReturn(Optional.empty());

    assertThrows(ReportPortalException.class,
        () -> sut.getTestCaseInTestPlan(projectId, testPlanId, testCaseId1));
    verify(tmsTestCaseRepository).findByProjectIdAndId(projectId, testCaseId1);
    verifyNoInteractions(tmsTestPlanTestCaseRepository);
  }

  @Test
  void getTestCaseInTestPlan_WhenTestCaseNotInPlan_ShouldThrowException() {
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId1))
        .thenReturn(Optional.of(testCase1));
    when(tmsTestPlanTestCaseRepository.findTestCaseIdsByTestPlanId(testPlanId))
        .thenReturn(Collections.emptyList());

    assertThrows(ReportPortalException.class,
        () -> sut.getTestCaseInTestPlan(projectId, testPlanId, testCaseId1));
    verify(tmsTestPlanTestCaseRepository).findTestCaseIdsByTestPlanId(testPlanId);
    verifyNoInteractions(tmsTestCaseExecutionService);
  }

  private static TmsBatchSelectionRQ selectAll() {
    return TmsBatchSelectionRQ.builder().selectAll(true).excludedIds(List.of(9L)).build();
  }

  @Test
  void delete_WithSelection_ShouldDeleteResolvedTestCases() {
    var request = BatchDeleteTestCasesRQ.builder().selection(selectAll()).build();
    when(tmsTestCaseSelectionResolver.resolveForEdit(projectId, request))
        .thenReturn(SELECTED_TEST_CASE_IDS);

    sut.delete(membershipDetails, user, request);

    verify(tmsTestCaseAttributeService).deleteAllByTestCaseIds(SELECTED_TEST_CASE_IDS);
    verify(tmsTestCaseVersionService).deleteAllByTestCaseIds(SELECTED_TEST_CASE_IDS);
    verify(tmsTestPlanTestCaseRepository).deleteAllByTestCaseIds(SELECTED_TEST_CASE_IDS);
    verify(tmsTestCaseRepository).deleteAllByTestCaseIds(projectId, SELECTED_TEST_CASE_IDS);
  }

  @Test
  void patch_WithSelection_ShouldPatchAndReturnResolvedTestCases() {
    var request = BatchPatchTestCasesRQ.builder().selection(selectAll()).priority("HIGH").build();
    when(tmsTestCaseSelectionResolver.resolveForEdit(projectId, request))
        .thenReturn(SELECTED_TEST_CASE_IDS);
    when(tmsTestCaseMapper.toBatchPatchTestCasesRS(null, request))
        .thenReturn(BatchPatchTestCasesRS.builder().priority("HIGH").build());

    var response = sut.patch(projectId, request);

    verify(tmsTestCaseRepository).patch(eq(projectId), eq(SELECTED_TEST_CASE_IDS), isNull(),
        any());
    assertEquals(SELECTED_TEST_CASE_IDS, response.getTestCaseIds());
  }

  @Test
  void patchTestCaseAttributes_WithSelection_ShouldPatchResolvedTestCases() {
    var request = BatchPatchTestCaseAttributesRQ.builder()
        .selection(selectAll())
        .attributeKeysToAdd(Set.of("smoke"))
        .build();
    when(tmsTestCaseSelectionResolver.resolveForEdit(projectId, request))
        .thenReturn(SELECTED_TEST_CASE_IDS);
    when(tmsAttributeService.resolveTagIdsByKeys(projectId, Set.of("smoke")))
        .thenReturn(List.of(3L));

    sut.patchTestCaseAttributes(projectId, request);

    verify(tmsTestCaseAttributeService).addAttributesToTestCases(SELECTED_TEST_CASE_IDS,
        List.of(3L));
  }

  @Test
  void duplicate_WithSelection_ShouldValidateResolvedTestCases() {
    var request = BatchDuplicateTestCasesRQ.builder()
        .selection(selectAll())
        .testFolderId(testFolderId)
        .build();
    when(tmsTestCaseSelectionResolver.resolveForDuplicate(projectId, request))
        .thenReturn(SELECTED_TEST_CASE_IDS);
    when(tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId,
        SELECTED_TEST_CASE_IDS)).thenReturn(List.of());

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.duplicate(membershipDetails, user, request));

    assertEquals(NOT_FOUND, exception.getErrorType());
    verify(tmsTestFolderService, never()).resolveTargetFolderId(anyLong(), any(), any());
  }

  @Test
  void reorder_ShouldMoveBlockBeforeAnchorKeepingCurrentOrder() {
    when(tmsTestFolderService.existsById(1L, 60L)).thenReturn(true);
    when(tmsTestCaseRepository.findIdsInCustomOrderForUpdate(1L, 60L))
        .thenReturn(List.of(10L, 11L, 12L, 13L, 14L));

    sut.reorder(1L, 60L, BatchReorderTestCasesRQ.builder()
        .testCaseIds(List.of(14L, 12L)).beforeTestCaseId(11L).build());

    verify(tmsTestCaseRepository).updatePositions(1L, 60L, List.of(10L, 12L, 14L, 11L, 13L));
  }

  @Test
  void reorder_ShouldLockFolderBeforeReadingCustomOrder() {
    when(tmsTestFolderService.existsById(1L, 60L)).thenReturn(true);
    when(tmsTestCaseRepository.findIdsInCustomOrderForUpdate(1L, 60L))
        .thenReturn(List.of(10L, 11L));

    sut.reorder(1L, 60L, BatchReorderTestCasesRQ.builder()
        .testCaseIds(List.of(11L)).beforeTestCaseId(10L).build());

    var order = inOrder(tmsTestCaseRepository);
    order.verify(tmsTestCaseRepository).lockTestFoldersForCustomOrder(1L, List.of(60L));
    order.verify(tmsTestCaseRepository).findIdsInCustomOrderForUpdate(1L, 60L);
    order.verify(tmsTestCaseRepository).updatePositions(1L, 60L, List.of(11L, 10L));
  }

  @Test
  void reorder_ShouldMoveBlockAfterAnchor() {
    when(tmsTestFolderService.existsById(1L, 60L)).thenReturn(true);
    when(tmsTestCaseRepository.findIdsInCustomOrderForUpdate(1L, 60L))
        .thenReturn(List.of(10L, 11L, 12L));

    sut.reorder(1L, 60L, BatchReorderTestCasesRQ.builder()
        .testCaseIds(List.of(10L)).afterTestCaseId(12L).build());

    verify(tmsTestCaseRepository).updatePositions(1L, 60L, List.of(11L, 12L, 10L));
  }

  @Test
  void reorder_ShouldRejectTestCaseFromAnotherFolder() {
    when(tmsTestFolderService.existsById(1L, 60L)).thenReturn(true);
    when(tmsTestCaseRepository.findIdsInCustomOrderForUpdate(1L, 60L))
        .thenReturn(List.of(10L, 11L));
    var request = BatchReorderTestCasesRQ.builder()
        .testCaseIds(List.of(99L)).beforeTestCaseId(10L).build();

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.reorder(1L, 60L, request));

    assertTrue(exception.getMessage().contains("[99]"));
    verify(tmsTestCaseRepository, never()).updatePositions(anyLong(), anyLong(), anyList());
  }

  @Test
  void reorder_ShouldRejectRequestWithoutAnchor() {
    when(tmsTestFolderService.existsById(1L, 60L)).thenReturn(true);
    var request = BatchReorderTestCasesRQ.builder().testCaseIds(List.of(10L)).build();

    assertThrows(ReportPortalException.class, () -> sut.reorder(1L, 60L, request));
    verify(tmsTestCaseRepository, never()).findIdsInCustomOrderForUpdate(anyLong(), anyLong());
  }

  @Test
  void patch_WithBatchMoveToAnotherFolder_ShouldAppendMovedInTestCasesToEndOfCustomOrder() {
    var patchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(List.of(3L, 1L, 2L))
        .testFolderId(5L)
        .build();
    when(tmsTestFolderService.resolveTargetFolderId(projectId, 5L, null)).thenReturn(5L);
    // Before the move folder 5 holds 1 and 7; after it, 2 and 3 have no position yet
    when(tmsTestCaseRepository.findIdsInCustomOrderForUpdate(projectId, 5L))
        .thenReturn(List.of(1L, 7L))
        .thenReturn(List.of(1L, 7L, 2L, 3L));

    sut.patch(projectId, patchRequest);

    var order = inOrder(tmsTestCaseRepository);
    order.verify(tmsTestCaseRepository).patch(projectId, List.of(3L, 1L, 2L), 5L, null);
    // 1 was already in the folder and keeps its place; 3 and 2 go last, in request order
    order.verify(tmsTestCaseRepository).updatePositions(projectId, 5L, List.of(1L, 7L, 3L, 2L));
  }

  @Test
  void patch_WithBatchMove_ShouldLockSourceAndTargetFoldersBeforeTouchingTestCases() {
    var patchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(List.of(3L, 4L))
        .testFolderId(5L)
        .build();
    when(tmsTestFolderService.resolveTargetFolderId(projectId, 5L, null)).thenReturn(5L);
    when(tmsTestCaseRepository.findTestFolderIdsByProjectIdAndIds(projectId, List.of(3L, 4L)))
        .thenReturn(List.of(8L, 2L));
    when(tmsTestCaseRepository.findIdsInCustomOrderForUpdate(projectId, 5L))
        .thenReturn(List.of(7L))
        .thenReturn(List.of(7L, 3L, 4L));

    sut.patch(projectId, patchRequest);

    var order = inOrder(tmsTestCaseRepository);
    order.verify(tmsTestCaseRepository)
        .lockTestFoldersForCustomOrder(projectId, Set.of(2L, 5L, 8L));
    order.verify(tmsTestCaseRepository).findIdsInCustomOrderForUpdate(projectId, 5L);
    order.verify(tmsTestCaseRepository).patch(projectId, List.of(3L, 4L), 5L, null);
    order.verify(tmsTestCaseRepository).updatePositions(projectId, 5L, List.of(7L, 3L, 4L));
  }

  @Test
  void patch_WithBatchMoveToSameFolder_ShouldNotChangeCustomOrder() {
    var patchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(List.of(1L))
        .testFolderId(5L)
        .build();
    when(tmsTestFolderService.resolveTargetFolderId(projectId, 5L, null)).thenReturn(5L);
    when(tmsTestCaseRepository.findIdsInCustomOrderForUpdate(projectId, 5L))
        .thenReturn(List.of(7L, 1L));

    sut.patch(projectId, patchRequest);

    verify(tmsTestCaseRepository).patch(projectId, List.of(1L), 5L, null);
    verify(tmsTestCaseRepository, never()).updatePositions(anyLong(), anyLong(), anyList());
  }

  @Test
  void patch_WithBatchPriorityOnly_ShouldNotTouchCustomOrder() {
    var patchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(List.of(1L))
        .priority("HIGH")
        .build();

    sut.patch(projectId, patchRequest);

    verify(tmsTestCaseRepository, never()).findIdsInCustomOrderForUpdate(anyLong(), anyLong());
    verify(tmsTestCaseRepository, never()).updatePositions(anyLong(), anyLong(), anyList());
  }

  @Test
  void patch_WhenTestCaseMovesToAnotherFolder_ShouldAppendItToEndOfCustomOrder() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);
    var targetFolder = new TmsTestFolder();
    targetFolder.setId(9L);
    testCase.setPosition(2L);
    var moveRQ = new TmsTestCaseRQ();
    moveRQ.setTestFolderId(9L);
    var convertedTestCase = new TmsTestCase();
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));
    when(tmsTestFolderService.existsById(projectId, 9L)).thenReturn(true);
    when(tmsTestCaseMapper.convertFromPatchRQ(projectId, moveRQ, 9L)).thenReturn(convertedTestCase);
    doAnswer(invocation -> {
      testCase.setTestFolder(targetFolder);
      return null;
    }).when(tmsTestCaseMapper).patch(testCase, convertedTestCase);
    when(tmsTestCaseMapper.convert(eq(testCase), any(), any(), any())).thenReturn(testCaseRS);
    when(tmsTestCaseRepository.findIdsInCustomOrderForUpdate(projectId, 9L))
        .thenReturn(List.of(testCaseId, 20L, 21L));

    var result = sut.patch(membershipDetails, user, testCaseId, moveRQ);

    assertEquals(testCaseRS, result);
    assertNull(testCase.getPosition());
    var order = inOrder(tmsTestCaseMapper, tmsTestCaseRepository);
    order.verify(tmsTestCaseMapper).convert(eq(testCase), any(), any(), any());
    order.verify(tmsTestCaseRepository).updatePositions(projectId, 9L,
        List.of(20L, 21L, testCaseId));
  }

  @Test
  void patch_WhenTestCaseStaysInFolder_ShouldNotChangeCustomOrder() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);
    var renameRQ = new TmsTestCaseRQ();
    renameRQ.setName("Renamed");
    var convertedTestCase = new TmsTestCase();
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));
    when(tmsTestCaseMapper.convertFromPatchRQ(projectId, renameRQ, null))
        .thenReturn(convertedTestCase);
    when(tmsTestCaseMapper.convert(eq(testCase), any(), any(), any())).thenReturn(testCaseRS);

    assertEquals(testCaseRS, sut.patch(membershipDetails, user, testCaseId, renameRQ));

    verify(tmsTestCaseRepository, never()).findIdsInCustomOrderForUpdate(anyLong(), anyLong());
    verify(tmsTestCaseRepository, never()).updatePositions(anyLong(), anyLong(), anyList());
  }

  @Test
  void applyAutoReady_WhenScoreMeetsThreshold_ShouldSetReady() {
    testCase.setOrigin(TmsTestCaseOrigin.AI);
    testCase.setStatus(TmsTestCaseStatus.DRAFT);
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));
    when(tmsTestCaseVersionService.getDefaultVersion(testCaseId)).thenReturn(testCaseVersion);
    when(tmsTestCaseQualityService.buildMetrics(testCaseVersion))
        .thenReturn(TmsTestCaseMetricsRS.builder().overallScore(90).obsolete(false).build());

    sut.applyAutoReady(projectId, testCaseId, 80);

    assertEquals(TmsTestCaseStatus.READY, testCase.getStatus());
    verify(tmsTestCaseRepository).save(testCase);
  }

  @Test
  void applyAutoReady_WhenScoreBelowThreshold_ShouldStayDraftAndNotSave() {
    testCase.setOrigin(TmsTestCaseOrigin.AI);
    testCase.setStatus(TmsTestCaseStatus.DRAFT);
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));
    when(tmsTestCaseVersionService.getDefaultVersion(testCaseId)).thenReturn(testCaseVersion);
    when(tmsTestCaseQualityService.buildMetrics(testCaseVersion))
        .thenReturn(TmsTestCaseMetricsRS.builder().overallScore(60).obsolete(false).build());

    sut.applyAutoReady(projectId, testCaseId, 80);

    assertEquals(TmsTestCaseStatus.DRAFT, testCase.getStatus());
    verify(tmsTestCaseRepository, never()).save(any());
  }

  @Test
  void applyAutoReady_WhenNoMetrics_ShouldNotChangeStatus() {
    testCase.setOrigin(TmsTestCaseOrigin.AI);
    testCase.setStatus(TmsTestCaseStatus.DRAFT);
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));
    when(tmsTestCaseVersionService.getDefaultVersion(testCaseId)).thenReturn(testCaseVersion);
    when(tmsTestCaseQualityService.buildMetrics(testCaseVersion)).thenReturn(null);

    sut.applyAutoReady(projectId, testCaseId, 80);

    assertEquals(TmsTestCaseStatus.DRAFT, testCase.getStatus());
    verify(tmsTestCaseRepository, never()).save(any());
  }

  @Test
  void applyAutoReady_WhenScoreObsolete_ShouldNotChangeStatus() {
    testCase.setOrigin(TmsTestCaseOrigin.AI);
    testCase.setStatus(TmsTestCaseStatus.DRAFT);
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.of(testCase));
    when(tmsTestCaseVersionService.getDefaultVersion(testCaseId)).thenReturn(testCaseVersion);
    when(tmsTestCaseQualityService.buildMetrics(testCaseVersion))
        .thenReturn(TmsTestCaseMetricsRS.builder().overallScore(95).obsolete(true).build());

    sut.applyAutoReady(projectId, testCaseId, 80);

    assertEquals(TmsTestCaseStatus.DRAFT, testCase.getStatus());
    verify(tmsTestCaseRepository, never()).save(any());
  }

  @Test
  void applyAutoReady_WhenTestCaseNotFound_ShouldDoNothing() {
    when(tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId))
        .thenReturn(Optional.empty());

    sut.applyAutoReady(projectId, testCaseId, 80);

    verifyNoInteractions(tmsTestCaseVersionService);
    verify(tmsTestCaseQualityService, never()).buildMetrics(any());
    verify(tmsTestCaseRepository, never()).save(any());
  }

  @Test
  void applyAutoReadyBatch_WithEmptyCollection_ShouldDoNothing() {
    sut.applyAutoReadyBatch(projectId, List.of(), 80);

    verifyNoInteractions(tmsTestCaseVersionService);
    verify(tmsTestCaseQualityService, never()).buildMetricsBatch(any());
    verify(tmsTestCaseRepository, never()).saveAll(any());
  }

  @Test
  void applyAutoReadyBatch_WithMixedScores_ShouldOnlyPromoteQualifyingAiDrafts() {
    var readyCandidate = new TmsTestCase();
    readyCandidate.setId(10L);
    readyCandidate.setOrigin(TmsTestCaseOrigin.AI);
    readyCandidate.setStatus(TmsTestCaseStatus.DRAFT);
    var draftCandidate = new TmsTestCase();
    draftCandidate.setId(11L);
    draftCandidate.setOrigin(TmsTestCaseOrigin.AI);
    draftCandidate.setStatus(TmsTestCaseStatus.DRAFT);
    var obsoleteCandidate = new TmsTestCase();
    obsoleteCandidate.setId(12L);
    obsoleteCandidate.setOrigin(TmsTestCaseOrigin.AI);
    obsoleteCandidate.setStatus(TmsTestCaseStatus.DRAFT);
    var noVersionCandidate = new TmsTestCase();
    noVersionCandidate.setId(13L);
    noVersionCandidate.setOrigin(TmsTestCaseOrigin.AI);
    noVersionCandidate.setStatus(TmsTestCaseStatus.DRAFT);

    var readyVersion = new TmsTestCaseVersion();
    readyVersion.setId(100L);
    var draftVersion = new TmsTestCaseVersion();
    draftVersion.setId(101L);
    var obsoleteVersion = new TmsTestCaseVersion();
    obsoleteVersion.setId(102L);

    var testCases = List.of(readyCandidate, draftCandidate, obsoleteCandidate, noVersionCandidate);

    when(tmsTestCaseVersionService.getDefaultVersions(List.of(10L, 11L, 12L, 13L)))
        .thenReturn(Map.of(10L, readyVersion, 11L, draftVersion, 12L, obsoleteVersion));
    when(tmsTestCaseQualityService.buildMetricsBatch(any())).thenReturn(Map.of(
        100L, TmsTestCaseMetricsRS.builder().overallScore(90).obsolete(false).build(),
        101L, TmsTestCaseMetricsRS.builder().overallScore(60).obsolete(false).build(),
        102L, TmsTestCaseMetricsRS.builder().overallScore(95).obsolete(true).build()));

    sut.applyAutoReadyBatch(projectId, testCases, 80);

    assertEquals(TmsTestCaseStatus.READY, readyCandidate.getStatus());
    assertEquals(TmsTestCaseStatus.DRAFT, draftCandidate.getStatus());
    assertEquals(TmsTestCaseStatus.DRAFT, obsoleteCandidate.getStatus());
    assertEquals(TmsTestCaseStatus.DRAFT, noVersionCandidate.getStatus());

    verify(tmsTestCaseRepository).saveAll(argThat((List<TmsTestCase> saved) ->
        saved.size() == 1 && saved.contains(readyCandidate)));
  }

  @Test
  void applyAutoReadyBatch_WithManualOrAlreadyReadyCases_ShouldNeverTouchThem() {
    var manualDraft = new TmsTestCase();
    manualDraft.setId(20L);
    manualDraft.setOrigin(TmsTestCaseOrigin.MANUAL);
    manualDraft.setStatus(TmsTestCaseStatus.DRAFT);
    var aiReady = new TmsTestCase();
    aiReady.setId(21L);
    aiReady.setOrigin(TmsTestCaseOrigin.AI);
    aiReady.setStatus(TmsTestCaseStatus.READY);

    sut.applyAutoReadyBatch(projectId, List.of(manualDraft, aiReady), 80);

    assertEquals(TmsTestCaseStatus.DRAFT, manualDraft.getStatus());
    assertEquals(TmsTestCaseStatus.READY, aiReady.getStatus());
    verifyNoInteractions(tmsTestCaseVersionService);
    verify(tmsTestCaseRepository, never()).saveAll(any());
  }

  @Test
  void applyAutoReadyBatch_WhenNoneQualify_ShouldNotCallSaveAll() {
    var candidate = new TmsTestCase();
    candidate.setId(10L);
    candidate.setOrigin(TmsTestCaseOrigin.AI);
    candidate.setStatus(TmsTestCaseStatus.DRAFT);

    when(tmsTestCaseVersionService.getDefaultVersions(List.of(10L))).thenReturn(Map.of());

    sut.applyAutoReadyBatch(projectId, List.of(candidate), 80);

    verify(tmsTestCaseRepository, never()).saveAll(any());
  }

  @Test
  void getEntitiesByDisplayIds_ShouldDelegateToRepository() {
    var testCases = List.of(testCase);
    when(tmsTestCaseRepository.findByProjectIdAndDisplayIdIn(projectId, List.of("TC-1", "TC-2")))
        .thenReturn(testCases);

    var result = sut.getEntitiesByDisplayIds(projectId, List.of("TC-1", "TC-2"));

    assertEquals(testCases, result);
  }
}
