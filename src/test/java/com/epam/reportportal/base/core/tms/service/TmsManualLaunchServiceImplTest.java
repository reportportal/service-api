package com.epam.reportportal.base.core.tms.service;

import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.BAD_REQUEST_ERROR;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.LAUNCH_NOT_FOUND;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.NOT_FOUND;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.item.TestItemService;
import com.epam.reportportal.base.core.launch.DeleteLaunchHandler;
import com.epam.reportportal.base.core.launch.attribute.impl.RetentionPolicyAttributeHandler;
import com.epam.reportportal.base.core.tms.dto.AddTestCaseToLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.CreateTmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.CreateTmsManualLaunchRS;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchExecutionStatisticRS;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchRS;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionCommentRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionCommentRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestPlanAttributeRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchAddTestCasesToLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteManualLaunchesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteTestCaseExecutionsRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationResultRS;
import com.epam.reportportal.base.core.tms.dto.batch.TmsBatchSelectionRQ;
import com.epam.reportportal.base.core.tms.mapper.TmsManualLaunchMapper;
import com.epam.reportportal.base.core.user.GetUserHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseExecutionRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.filterable.TmsManualLaunchFilterableRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.LaunchTypeEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.LaunchAttribute;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsQuickLaunch;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestPlan;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.ItemAttributesRQ;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;

@ExtendWith(MockitoExtension.class)
class TmsManualLaunchServiceImplTest {

  private static final int LAUNCH_MAX_TEST_CASES = 5;
  private static final ItemAttributesRQ QUICK_LAUNCH_MARKER =
      new ItemAttributesRQ(TmsQuickLaunch.ATTRIBUTE_KEY, TmsQuickLaunch.ATTRIBUTE_VALUE, true);
  private static final ItemAttributesRQ USER_ATTRIBUTE = new ItemAttributesRQ("browser", "chrome");
  private static final long NEW_TEST_PLAN_ID = 301L;
  private static final long MILESTONE_ID = 7L;

  private final long projectId = 1L;
  private final long launchId = 100L;
  private final long testCaseId = 200L;
  private final long testPlanId = 300L;
  @Mock
  private LaunchRepository launchRepository;
  @Mock
  private TmsManualLaunchFilterableRepository tmsManualLaunchFilterableRepository;
  @Mock
  private TmsManualLaunchMapper tmsManualLaunchMapper;
  @Mock
  private TmsManualLaunchAttributeService tmsManualLaunchAttributeService;
  @Mock
  private TestItemService testItemService;
  @Mock
  private DeleteLaunchHandler deleteLaunchHandler;
  @Mock
  private TestFolderItemServiceImpl testFolderItemService;
  @Mock
  private TmsStepExecutionService tmsStepExecutionService;
  @Mock
  private GetUserHandler getUserHandler;
  @Mock
  private TmsTestPlanService tmsTestPlanService;
  @Mock
  private TmsTestCaseExecutionService tmsTestCaseExecutionService;
  @Mock
  private TmsTestCaseService tmsTestCaseService;
  @Mock
  private RetentionPolicyAttributeHandler retentionPolicyAttributeHandler;
  @Mock
  private PlatformTransactionManager transactionManager;
  @Mock
  private TmsFolderTestCaseResolver tmsFolderTestCaseResolver;
  @Mock
  private TmsTestCaseExecutionRepository tmsTestCaseExecutionRepository;
  @Mock
  private TmsAddTestCasesLimits tmsAddTestCasesLimits;
  @Mock
  private TmsTestCaseSelectionResolver tmsTestCaseSelectionResolver;
  @Mock
  private TmsTestCaseExecutionSelectionResolver tmsTestCaseExecutionSelectionResolver;
  @Mock
  private TmsDisplayIdService tmsDisplayIdService;
  @InjectMocks
  private TmsManualLaunchServiceImpl sut;
  private MembershipDetails membershipDetails;
  private ReportPortalUser user;
  private Launch launch;
  private CreateTmsManualLaunchRQ createLaunchRQ;
  private CreateTmsManualLaunchRS createLaunchRS;
  private TmsManualLaunchRS launchRS;

  @BeforeEach
  void setUp() {
    membershipDetails = mock(MembershipDetails.class);
    user = mock(ReportPortalUser.class);
  
    launch = new Launch();
    launch.setId(launchId);
    launch.setProjectId(projectId);
    launch.setUserId(2L);
    launch.setTestPlanId(testPlanId);
    launch.setLaunchType(LaunchTypeEnum.MANUAL);

    createLaunchRQ = new CreateTmsManualLaunchRQ();
    createLaunchRQ.setName("Test Launch");

    createLaunchRS = new CreateTmsManualLaunchRS();
    createLaunchRS.setId(launchId);

    launchRS = new TmsManualLaunchRS();
    launchRS.setId(launchId);
    launchRS.setName("Test Launch");

    // Manual setting of dependencies that are injected via setters in the service
    sut.setTmsTestCaseExecutionService(tmsTestCaseExecutionService);
    sut.setTmsTestCaseService(tmsTestCaseService);
    sut.setTransactionManager(transactionManager);
    lenient().when(tmsAddTestCasesLimits.getLaunchMaxTestCases()).thenReturn(LAUNCH_MAX_TEST_CASES);
    // Without a selection the resolver returns the IDs of the request
    lenient().when(tmsTestCaseExecutionSelectionResolver.resolveForDelete(anyLong(), any()))
        .thenAnswer(invocation -> invocation.<BatchDeleteTestCaseExecutionsRQ>getArgument(1)
            .getExecutionIds());
  }

  // -------------------------------------------------------------------------
  // CREATE
  // -------------------------------------------------------------------------

  @Test
  void create_WithValidData_ShouldCreateAndReturnLaunch() {
    createLaunchRQ.setTestCaseIds(List.of(testCaseId));
    when(tmsDisplayIdService.generateManualLaunchDisplayId(projectId)).thenReturn("ML-1");

    when(tmsManualLaunchMapper.convertFromCreateTmsManualLaunchRQ(projectId, user, createLaunchRQ))
        .thenReturn(launch);
    when(launchRepository.save(launch)).thenReturn(launch);

    BatchTestCaseOperationResultRS batchResult = new BatchTestCaseOperationResultRS();
    when(tmsTestCaseExecutionService.addTestCasesToLaunch(projectId, launch, List.of(testCaseId)))
        .thenReturn(batchResult);
    when(tmsManualLaunchMapper.convertToCreateTmsManualLaunchRS(launch, batchResult))
        .thenReturn(createLaunchRS);

    var result = sut.create(projectId, user, createLaunchRQ);

    assertNotNull(result);
    assertEquals(launchId, result.getId());
    assertEquals(LaunchTypeEnum.MANUAL, launch.getLaunchType());
    assertEquals(StatusEnum.IN_PROGRESS, launch.getStatus());

    verify(tmsManualLaunchMapper).convertFromCreateTmsManualLaunchRQ(projectId, user,
        createLaunchRQ);
    verify(launchRepository, times(2)).save(launch);
    verify(launchRepository).refresh(launch);
    verify(retentionPolicyAttributeHandler).handleLaunchStart(launch);
    var order = inOrder(tmsTestCaseExecutionService, tmsDisplayIdService);
    order.verify(tmsTestCaseExecutionService).addTestCasesToLaunch(projectId, launch, List.of(testCaseId));
    order.verify(tmsDisplayIdService).generateManualLaunchDisplayId(projectId);
    assertEquals("ML-1", launch.getDisplayId());
  }

  @Test
  void createWithEmptyTestCaseIdsAddsWholePlanAtLaunchLimit() {
    var planIds = List.of(10L, 20L, 30L, 40L, 50L);
    createLaunchRQ.setTestPlan(new TmsManualLaunchTestPlanRQ(testPlanId));
    createLaunchRQ.setTestCaseIds(Collections.emptyList());
    stubCreateLaunch();
    when(tmsTestPlanService.getTestCaseIdsAddedToPlan(projectId, testPlanId)).thenReturn(planIds);

    var result = sut.create(projectId, user, createLaunchRQ);

    assertNotNull(result);
    verify(launchRepository).refresh(launch);
    verify(tmsTestPlanService).getTestCaseIdsAddedToPlan(projectId, testPlanId);
    verify(tmsTestCaseExecutionService).addTestCasesToLaunch(projectId, launch, planIds);
  }

  @Test
  void createWithWholePlanOverLaunchLimitThrowsBadRequestAndSavesNoLaunch() {
    createLaunchRQ.setTestPlan(new TmsManualLaunchTestPlanRQ(testPlanId));
    when(tmsTestPlanService.getTestCaseIdsAddedToPlan(projectId, testPlanId))
        .thenReturn(List.of(1L, 2L, 3L, 4L, 5L, 6L));

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.create(projectId, user, createLaunchRQ));

    assertEquals(BAD_REQUEST_ERROR, exception.getErrorType());
    assertTrue(exception.getMessage().contains("Request contains 6 test cases, the limit per request is 5"));
    verify(launchRepository, never()).save(any());
    verifyNoInteractions(tmsTestCaseExecutionService);
  }

  @Test
  void create_WithTestPlanOfAnotherProject_ShouldThrowNotFoundAndNotSaveLaunch() {
    TmsManualLaunchTestPlanRQ planRQ = new TmsManualLaunchTestPlanRQ();
    planRQ.setId(testPlanId);
    createLaunchRQ.setTestPlan(planRQ);
    createLaunchRQ.setTestCaseIds(List.of(testCaseId));

    doThrow(new ReportPortalException(NOT_FOUND, "plan"))
        .when(tmsTestPlanService).verifyTestPlanExists(projectId, testPlanId);

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.create(projectId, user, createLaunchRQ));
    assertEquals(NOT_FOUND, exception.getErrorType());

    verify(launchRepository, never()).save(any());
    verify(tmsTestCaseExecutionService, never()).addTestCasesToLaunch(anyLong(), any(), any());
  }

  @Test
  void patch_WithTestPlanOfAnotherProject_ShouldThrowNotFoundAndNotSaveLaunch() {
    TmsManualLaunchTestPlanRQ planRQ = new TmsManualLaunchTestPlanRQ();
    planRQ.setId(testPlanId);
    var patchRQ = new TmsManualLaunchRQ();
    patchRQ.setTestPlan(planRQ);

    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));
    doThrow(new ReportPortalException(NOT_FOUND, "plan"))
        .when(tmsTestPlanService).verifyTestPlanExists(projectId, testPlanId);

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.patch(projectId, user, launchId, patchRQ));
    assertEquals(NOT_FOUND, exception.getErrorType());

    verify(tmsManualLaunchMapper, never()).patch(any(), any());
    verify(launchRepository, never()).save(any());
  }

  @Test
  void create_WithoutTestPlanAndEmptyTestCaseIds_ShouldCreateEmptyLaunchWithoutPlanLookup() {
    launch.setTestPlanId(null);
    createLaunchRQ.setTestCaseIds(Collections.emptyList());

    when(tmsManualLaunchMapper.convertFromCreateTmsManualLaunchRQ(projectId, user, createLaunchRQ))
        .thenReturn(launch);
    when(launchRepository.save(launch)).thenReturn(launch);

    BatchTestCaseOperationResultRS batchResult = new BatchTestCaseOperationResultRS();
    when(tmsTestCaseExecutionService.addTestCasesToLaunch(projectId, launch, List.of()))
        .thenReturn(batchResult);
    when(tmsManualLaunchMapper.convertToCreateTmsManualLaunchRS(launch, batchResult))
        .thenReturn(createLaunchRS);

    var result = sut.create(projectId, user, createLaunchRQ);

    assertNotNull(result);
    assertEquals(launchId, result.getId());
    verify(tmsTestPlanService, never()).getTestCaseIdsAddedToPlan(anyLong(), any());
    verify(tmsTestCaseExecutionService).addTestCasesToLaunch(projectId, launch, List.of());
  }

  @Test
  void create_WithTestPlanWithoutIdAndNullTestCaseIds_ShouldCreateEmptyLaunchWithoutPlanLookup() {
    launch.setTestPlanId(null);
    createLaunchRQ.setTestPlan(new TmsManualLaunchTestPlanRQ());
    createLaunchRQ.setTestCaseIds(null);

    when(tmsManualLaunchMapper.convertFromCreateTmsManualLaunchRQ(projectId, user, createLaunchRQ))
        .thenReturn(launch);
    when(launchRepository.save(launch)).thenReturn(launch);

    BatchTestCaseOperationResultRS batchResult = new BatchTestCaseOperationResultRS();
    when(tmsTestCaseExecutionService.addTestCasesToLaunch(projectId, launch, List.of()))
        .thenReturn(batchResult);
    when(tmsManualLaunchMapper.convertToCreateTmsManualLaunchRS(launch, batchResult))
        .thenReturn(createLaunchRS);

    var result = sut.create(projectId, user, createLaunchRQ);

    assertNotNull(result);
    verify(tmsTestPlanService, never()).getTestCaseIdsAddedToPlan(anyLong(), any());
  }

  @Test
  void patchWithTestCaseIdsOverLaunchLimitThrowsBadRequestAndSavesNothing() {
    var patchRq = new TmsManualLaunchRQ();
    patchRq.setTestCaseIds(List.of(1L, 2L, 3L, 4L, 5L, 6L));

    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.patch(projectId, user, launchId, patchRq));

    assertEquals(BAD_REQUEST_ERROR, exception.getErrorType());
    verify(tmsManualLaunchMapper, never()).patch(any(), any());
    verify(launchRepository, never()).save(any());
    verifyNoInteractions(tmsTestCaseExecutionService);
  }

  // -------------------------------------------------------------------------
  // QUICK LAUNCH
  // -------------------------------------------------------------------------

  private void markAsQuickLaunch() {
    launch.setName("Quick launch for Sprint 25");
    launch.setAttributes(Set.of(new LaunchAttribute(TmsQuickLaunch.ATTRIBUTE_KEY,
        TmsQuickLaunch.ATTRIBUTE_VALUE, true)));
  }

  private static TmsManualLaunchRQ patchRequest(Consumer<TmsManualLaunchRQ> customizer) {
    var request = new TmsManualLaunchRQ();
    customizer.accept(request);
    return request;
  }

  static Stream<Arguments> quickLaunchForbiddenPatches() {
    return Stream.of(
        Arguments.of("new name", patchRequest(rq -> rq.setName("Renamed"))),
        Arguments.of("another test plan",
            patchRequest(rq -> rq.setTestPlan(new TmsManualLaunchTestPlanRQ(999L)))),
        Arguments.of("test plan unlinked",
            patchRequest(rq -> rq.setTestPlan(new TmsManualLaunchTestPlanRQ())))
    );
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("quickLaunchForbiddenPatches")
  void patch_QuickLaunchNameOrTestPlanChange_ShouldThrowBadRequestAndSaveNothing(String name,
      TmsManualLaunchRQ patchRq) {
    markAsQuickLaunch();
    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.patch(projectId, user, launchId, patchRq));

    assertEquals(BAD_REQUEST_ERROR, exception.getErrorType());
    verify(tmsManualLaunchMapper, never()).patch(any(), any());
    verify(launchRepository, never()).save(any());
  }

  @Test
  void patch_QuickLaunchSameNameAndTestPlan_ShouldSucceedWithoutMarkerFromRequest() {
    markAsQuickLaunch();
    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));
    when(launchRepository.save(launch)).thenReturn(launch);
    when(tmsManualLaunchMapper.convert(eq(launch), any())).thenReturn(launchRS);
    var patchRq = patchRequest(rq -> {
      rq.setName(launch.getName());
      rq.setTestPlan(new TmsManualLaunchTestPlanRQ(testPlanId));
      rq.setAttributes(List.of(USER_ATTRIBUTE, QUICK_LAUNCH_MARKER));
    });

    sut.patch(projectId, user, launchId, patchRq);

    verify(tmsManualLaunchMapper).patch(launch, patchRq);
    verify(tmsManualLaunchAttributeService).updateAttributes(launch, List.of(USER_ATTRIBUTE));
  }

  @Test
  void patch_OrphanQuickLaunchWithNewTestPlanFields_ShouldThrowBadRequestAndCreateNoPlan() {
    markAsQuickLaunch();
    launch.setTestPlanId(null);
    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));
    var patchRq = patchRequest(rq -> rq.setTestPlan(
        TmsManualLaunchTestPlanRQ.builder().name("X").milestoneId(7L).build()));

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.patch(projectId, user, launchId, patchRq));

    assertEquals(BAD_REQUEST_ERROR, exception.getErrorType());
    verify(tmsTestPlanService, never()).create(anyLong(), any());
    verify(tmsManualLaunchMapper, never()).patch(any(), any());
    verify(launchRepository, never()).save(any());
  }

  @Test
  void patch_OrphanQuickLaunchWithoutTestPlan_ShouldSucceed() {
    markAsQuickLaunch();
    launch.setTestPlanId(null);
    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));
    when(launchRepository.save(launch)).thenReturn(launch);
    when(tmsManualLaunchMapper.convert(eq(launch), any())).thenReturn(launchRS);
    var patchRq = patchRequest(rq -> rq.setDescription("Updated"));

    sut.patch(projectId, user, launchId, patchRq);

    verify(tmsManualLaunchMapper).patch(launch, patchRq);
    verify(tmsTestPlanService, never()).create(anyLong(), any());
    assertNull(launch.getTestPlanId());
  }

  @Test
  void create_WithQuickLaunchMarkerInRequest_ShouldDropMarker() {
    createLaunchRQ.setAttributes(List.of(USER_ATTRIBUTE, QUICK_LAUNCH_MARKER));
    when(tmsManualLaunchMapper.convertFromCreateTmsManualLaunchRQ(projectId, user, createLaunchRQ))
        .thenReturn(launch);
    when(launchRepository.save(launch)).thenReturn(launch);
    when(tmsTestCaseExecutionService.addTestCasesToLaunch(projectId, launch, List.of()))
        .thenReturn(new BatchTestCaseOperationResultRS());

    sut.create(projectId, user, createLaunchRQ);

    verify(tmsManualLaunchAttributeService).createAttributes(launch, List.of(USER_ATTRIBUTE));
  }

  // -------------------------------------------------------------------------
  // TEST PLAN LINK: new plan in the same operation, coverage of the linked plan
  // -------------------------------------------------------------------------

  private static TmsManualLaunchTestPlanRQ newTestPlanRq() {
    var attribute = new TmsTestPlanAttributeRQ();
    attribute.setKey("team");
    attribute.setValue("qa");
    return TmsManualLaunchTestPlanRQ.builder()
        .name("  New plan ")
        .description("Plan description")
        .milestoneId(MILESTONE_ID)
        .attributes(List.of(attribute))
        .build();
  }

  private static Stream<TmsManualLaunchTestPlanRQ> invalidTestPlans() {
    return Stream.of(
        TmsManualLaunchTestPlanRQ.builder().id(300L).name("Plan").milestoneId(MILESTONE_ID).build(),
        TmsManualLaunchTestPlanRQ.builder().id(300L).description("Plan description").build(),
        TmsManualLaunchTestPlanRQ.builder().name("  ").milestoneId(MILESTONE_ID).build(),
        TmsManualLaunchTestPlanRQ.builder().milestoneId(MILESTONE_ID).build(),
        TmsManualLaunchTestPlanRQ.builder().name("Plan").build(),
        // supplied but blank: rejected, not read as "no plan" (which unlinks on patch)
        TmsManualLaunchTestPlanRQ.builder().name("   ").build(),
        TmsManualLaunchTestPlanRQ.builder().description("").build(),
        TmsManualLaunchTestPlanRQ.builder().id(300L).attributes(List.of()).build(),
        // attributes without an id and a key would fail with 500 in the attribute service
        newTestPlanWithAttribute(null),
        newTestPlanWithAttribute(new TmsTestPlanAttributeRQ()),
        newTestPlanWithAttribute(attribute(null, "  ", "qa")),
        newTestPlanWithAttribute(attribute(null, null, "qa"))
    );
  }

  private static TmsManualLaunchTestPlanRQ newTestPlanWithAttribute(
      TmsTestPlanAttributeRQ attribute) {
    return TmsManualLaunchTestPlanRQ.builder().name("Plan").milestoneId(MILESTONE_ID)
        .attributes(Collections.singletonList(attribute)).build();
  }

  private static TmsTestPlanAttributeRQ attribute(Long id, String key, String value) {
    var attribute = new TmsTestPlanAttributeRQ();
    attribute.setId(id);
    attribute.setKey(key);
    attribute.setValue(value);
    return attribute;
  }

  private void stubNewTestPlanCreation() {
    var createdTestPlan = new TmsTestPlanRS();
    createdTestPlan.setId(NEW_TEST_PLAN_ID);
    when(tmsTestPlanService.create(eq(projectId), any())).thenReturn(createdTestPlan);
  }

  private void verifyNewTestPlanCreatedFromRequest() {
    verify(tmsTestPlanService).create(eq(projectId), argThat(testPlanRQ ->
        "New plan".equals(testPlanRQ.getName())
            && "Plan description".equals(testPlanRQ.getDescription())
            && Long.valueOf(MILESTONE_ID).equals(testPlanRQ.getMilestoneId())
            && testPlanRQ.getAttributes().size() == 1));
  }

  private void stubCreateLaunch() {
    when(tmsManualLaunchMapper.convertFromCreateTmsManualLaunchRQ(projectId, user, createLaunchRQ))
        .thenReturn(launch);
    when(launchRepository.save(launch)).thenReturn(launch);
    var batchResult = new BatchTestCaseOperationResultRS();
    when(tmsTestCaseExecutionService.addTestCasesToLaunch(eq(projectId), eq(launch), any()))
        .thenReturn(batchResult);
    when(tmsManualLaunchMapper.convertToCreateTmsManualLaunchRS(launch, batchResult))
        .thenReturn(createLaunchRS);
  }

  private TmsManualLaunchRQ stubPatchLaunch(TmsManualLaunchTestPlanRQ testPlan) {
    var patchRq = new TmsManualLaunchRQ();
    patchRq.setTestPlan(testPlan);
    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));
    when(launchRepository.save(launch)).thenReturn(launch);
    return patchRq;
  }

  @Test
  void createWithNewTestPlanShouldCreatePlanBeforeLaunchAndOnlyLinkIt() {
    createLaunchRQ.setTestPlan(newTestPlanRq());
    createLaunchRQ.setTestCaseIds(List.of(testCaseId));
    stubCreateLaunch();
    stubNewTestPlanCreation();

    sut.create(projectId, user, createLaunchRQ);

    var order = inOrder(tmsTestPlanService, launchRepository);
    order.verify(tmsTestPlanService).create(eq(projectId), any());
    order.verify(launchRepository, atLeastOnce()).save(launch);
    verifyNewTestPlanCreatedFromRequest();
    assertEquals(NEW_TEST_PLAN_ID, launch.getTestPlanId());
    verify(tmsTestPlanService, never()).verifyTestPlanExists(anyLong(), any());
    // as with an existing plan, test cases join the plan when they are executed
    verify(tmsTestPlanService, never()).addMissingTestCasesToTestPlan(anyLong(), any(), any());
  }

  @Test
  void createWithNewTestPlanAttributeGivenByIdOnlyShouldCreateThePlan() {
    createLaunchRQ.setTestPlan(newTestPlanWithAttribute(attribute(5L, null, null)));
    stubCreateLaunch();
    stubNewTestPlanCreation();

    sut.create(projectId, user, createLaunchRQ);

    verify(tmsTestPlanService).create(eq(projectId), any());
    assertEquals(NEW_TEST_PLAN_ID, launch.getTestPlanId());
  }

  @Test
  void createWhenNewTestPlanCannotBeCreatedShouldNotSaveLaunch() {
    createLaunchRQ.setTestPlan(newTestPlanRq());
    when(tmsTestPlanService.create(eq(projectId), any()))
        .thenThrow(new ReportPortalException(NOT_FOUND, "milestone"));

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.create(projectId, user, createLaunchRQ));

    assertEquals(NOT_FOUND, exception.getErrorType());
    verify(launchRepository, never()).save(any());
    verifyNoInteractions(tmsTestCaseExecutionService);
  }

  @ParameterizedTest
  @MethodSource("invalidTestPlans")
  void createWithInvalidTestPlanShouldThrowBadRequestAndCreateNothing(
      TmsManualLaunchTestPlanRQ testPlan) {
    createLaunchRQ.setTestPlan(testPlan);

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.create(projectId, user, createLaunchRQ));

    assertEquals(BAD_REQUEST_ERROR, exception.getErrorType());
    verifyNoInteractions(tmsTestPlanService);
    verify(launchRepository, never()).save(any());
  }

  @ParameterizedTest
  @MethodSource("invalidTestPlans")
  void patchWithInvalidTestPlanShouldThrowBadRequestAndKeepTheLink(
      TmsManualLaunchTestPlanRQ testPlan) {
    var patchRq = new TmsManualLaunchRQ();
    patchRq.setTestPlan(testPlan);
    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.patch(projectId, user, launchId, patchRq));

    assertEquals(BAD_REQUEST_ERROR, exception.getErrorType());
    verify(tmsManualLaunchMapper, never()).patch(any(), any());
    verify(launchRepository, never()).save(any());
    verifyNoInteractions(tmsTestPlanService);
    assertEquals(testPlanId, launch.getTestPlanId());
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(longs = 300L)
  void patchLinkingAnotherTestPlanShouldAddLaunchTestCasesToIt(Long previousTestPlanId) {
    launch.setTestPlanId(previousTestPlanId);
    var patchRq = stubPatchLaunch(new TmsManualLaunchTestPlanRQ(NEW_TEST_PLAN_ID));
    when(tmsTestCaseExecutionRepository.findTestCaseIdsByLaunchId(launchId))
        .thenReturn(Set.of(1L, 2L));

    sut.patch(projectId, user, launchId, patchRq);

    assertEquals(NEW_TEST_PLAN_ID, launch.getTestPlanId());
    verify(tmsTestPlanService).verifyTestPlanExists(projectId, NEW_TEST_PLAN_ID);
    verify(tmsTestPlanService).addMissingTestCasesToTestPlan(projectId, NEW_TEST_PLAN_ID,
        Set.of(1L, 2L));
  }

  @Test
  void patchWithSameTestPlanShouldNotAddLaunchTestCasesAgain() {
    var patchRq = stubPatchLaunch(new TmsManualLaunchTestPlanRQ(testPlanId));

    sut.patch(projectId, user, launchId, patchRq);

    assertEquals(testPlanId, launch.getTestPlanId());
    verify(tmsTestPlanService, never()).addMissingTestCasesToTestPlan(anyLong(), any(), any());
    verify(tmsTestCaseExecutionRepository, never()).findTestCaseIdsByLaunchId(any());
  }

  @Test
  void patchWithEmptyTestPlanShouldUnlinkAndKeepCoverageOfPreviousPlan() {
    var patchRq = stubPatchLaunch(new TmsManualLaunchTestPlanRQ());

    sut.patch(projectId, user, launchId, patchRq);

    assertNull(launch.getTestPlanId());
    verifyNoInteractions(tmsTestPlanService);
  }

  @Test
  void patchWithNewTestPlanShouldCreatePlanAndMoveLaunchWithItsTestCases() {
    var patchRq = stubPatchLaunch(newTestPlanRq());
    stubNewTestPlanCreation();
    when(tmsTestCaseExecutionRepository.findTestCaseIdsByLaunchId(launchId))
        .thenReturn(Set.of(1L, 2L));

    sut.patch(projectId, user, launchId, patchRq);

    verifyNewTestPlanCreatedFromRequest();
    assertEquals(NEW_TEST_PLAN_ID, launch.getTestPlanId());
    verify(tmsTestPlanService).addMissingTestCasesToTestPlan(projectId, NEW_TEST_PLAN_ID,
        Set.of(1L, 2L));
  }

  // -------------------------------------------------------------------------
  // GET BY ID
  // -------------------------------------------------------------------------

  @Test
  void getById_WhenLaunchExists_ShouldReturnLaunch() {
    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));

    var stats = new TmsManualLaunchExecutionStatisticRS();
    when(tmsTestCaseExecutionService.getTestCaseExecutionStatistic(launchId)).thenReturn(stats);

    var launchUser = new User();
    when(getUserHandler.getUserById(launch.getUserId())).thenReturn(launchUser);

    var testPlan = new TmsTestPlan();
    when(tmsTestPlanService.getEntityById(projectId, testPlanId)).thenReturn(testPlan);

    when(tmsManualLaunchMapper.convert(launch, stats, launchUser, testPlan)).thenReturn(launchRS);

    var result = sut.getById(projectId, launchId);

    assertNotNull(result);
    assertEquals(launchId, result.getId());
    verify(launchRepository).findManualLaunchByIdAndProjectId(launchId, projectId);
    verify(tmsTestCaseExecutionService).getTestCaseExecutionStatistic(launchId);
  }

  @Test
  void getById_WhenLaunchHasNoTestPlan_ShouldReturnLaunchWithoutPlanLookup() {
    launch.setTestPlanId(null);
    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));

    var stats = new TmsManualLaunchExecutionStatisticRS();
    when(tmsTestCaseExecutionService.getTestCaseExecutionStatistic(launchId)).thenReturn(stats);

    var launchUser = new User();
    when(getUserHandler.getUserById(launch.getUserId())).thenReturn(launchUser);

    when(tmsManualLaunchMapper.convert(launch, stats, launchUser, null)).thenReturn(launchRS);

    var result = sut.getById(projectId, launchId);

    assertNotNull(result);
    assertEquals(launchId, result.getId());
    verify(tmsTestPlanService, never()).getEntityById(any(), any());
  }

  @Test
  void getById_WhenLaunchDoesNotExist_ShouldThrowNotFoundException() {
    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.empty());

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.getById(projectId, launchId));
    assertEquals(NOT_FOUND, exception.getErrorType());

    verify(launchRepository).findManualLaunchByIdAndProjectId(launchId, projectId);
    verify(tmsTestCaseExecutionService, never()).getTestCaseExecutionStatistic(anyLong());
  }

  // -------------------------------------------------------------------------
  // DELETE
  // -------------------------------------------------------------------------

  @Test
  void delete_WhenLaunchExists_ShouldDeleteAllRelatedDataAndLaunch() {
    launch.setStatus(StatusEnum.IN_PROGRESS);
    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));
    when(membershipDetails.getProjectId()).thenReturn(projectId);
  
    sut.delete(membershipDetails, launchId, user);

    assertEquals(StatusEnum.INTERRUPTED, launch.getStatus());
    verify(launchRepository).findManualLaunchByIdAndProjectId(launchId, projectId);
    verify(launchRepository).save(launch);
    verify(tmsStepExecutionService).deleteByLaunchId(launchId);
    verify(tmsTestCaseExecutionService).deleteByLaunchId(launchId);
    verify(testFolderItemService).deleteByLaunchId(launchId);
    verify(testItemService).deleteByLaunchId(projectId, launchId);
    // attributes are removed by DeleteLaunchHandler via orphanRemoval, not by a bulk delete
    verifyNoInteractions(tmsManualLaunchAttributeService);
    verify(deleteLaunchHandler).deleteLaunch(launchId, membershipDetails, user);
  }

  @Test
  void delete_WhenLaunchDoesNotExist_ShouldThrowNotFoundException() {
    when(membershipDetails.getProjectId()).thenReturn(projectId);
    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.empty());
  
    var exception = assertThrows(ReportPortalException.class,
        () -> sut.delete(membershipDetails, launchId, user));
    assertEquals(NOT_FOUND, exception.getErrorType());
  
    verify(deleteLaunchHandler, never()).deleteLaunch(anyLong(), any(), any());
  }

  @Test
  void batchDeleteManualLaunches_WhenLaunchesExist_ShouldInterruptInProgressAndCallDelete() {
    launch.setStatus(StatusEnum.IN_PROGRESS);
    when(membershipDetails.getProjectId()).thenReturn(projectId);
    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));

    sut.batchDeleteManualLaunches(membershipDetails, new BatchDeleteManualLaunchesRQ(List.of(launchId)), user);

    assertEquals(StatusEnum.INTERRUPTED, launch.getStatus());
    verify(launchRepository).findManualLaunchByIdAndProjectId(launchId, projectId);
    verify(launchRepository).save(launch);
    verify(tmsStepExecutionService).deleteByLaunchId(launchId);
    verify(tmsTestCaseExecutionService).deleteByLaunchId(launchId);
    verify(testFolderItemService).deleteByLaunchId(launchId);
    verify(testItemService).deleteByLaunchId(projectId, launchId);
    // attributes are removed by DeleteLaunchHandler via orphanRemoval, not by a bulk delete
    verifyNoInteractions(tmsManualLaunchAttributeService);
    verify(deleteLaunchHandler).deleteLaunch(launchId, membershipDetails, user);
  }

  @Test
  void batchDeleteTestCaseExecutions_WithSelection_ShouldDeleteResolvedExecutions() {
    var rq = BatchDeleteTestCaseExecutionsRQ.builder()
        .selection(TmsBatchSelectionRQ.builder().selectAll(true).build())
        .build();
    when(launchRepository.existsByIdAndProjectId(launchId, projectId)).thenReturn(true);
    // doReturn: the passthrough answer of setUp would get a null request here
    doReturn(List.of(7L)).when(tmsTestCaseExecutionSelectionResolver)
        .resolveForDelete(launchId, rq);
    when(tmsTestCaseExecutionService.findExecutionIdsInLaunch(List.of(7L), launchId))
        .thenReturn(List.of(7L));

    sut.batchDeleteTestCaseExecutions(projectId, launchId, rq);

    verify(tmsTestCaseExecutionService).deleteTestCaseExecutionFromLaunch(projectId, launchId, 7L);
  }

  @Test
  void batchDeleteTestCaseExecutions_ShouldCheckAllIdsWithOneQueryAndReportMissing() {
    var rq = new BatchDeleteTestCaseExecutionsRQ();
    rq.setExecutionIds(List.of(1L, 2L, 1L));
    when(launchRepository.existsByIdAndProjectId(launchId, projectId)).thenReturn(true);
    when(tmsTestCaseExecutionService.findExecutionIdsInLaunch(List.of(1L, 2L, 1L), launchId))
        .thenReturn(List.of(1L));

    sut.batchDeleteTestCaseExecutions(projectId, launchId, rq);

    verify(tmsTestCaseExecutionService).deleteTestCaseExecutionFromLaunch(projectId, launchId, 1L);
    verify(tmsTestCaseExecutionService, never())
        .deleteTestCaseExecutionFromLaunch(projectId, launchId, 2L);
    verify(tmsTestCaseExecutionService, never()).existsByTestCaseExecutionIdAndLaunchId(any(), any());
    verify(tmsManualLaunchMapper).convertToBatchDeleteExecutionsResponse(
        eq(List.of(1L, 2L, 1L)), eq(List.of(1L)), argThat(errors -> errors.size() == 2));
  }

  @Test
  void batchDeleteTestCaseExecutions_WhenDeleteFails_ShouldPropagateException() {
    var rq = new BatchDeleteTestCaseExecutionsRQ();
    rq.setExecutionIds(List.of(1L, 2L));
    when(launchRepository.existsByIdAndProjectId(launchId, projectId)).thenReturn(true);
    when(tmsTestCaseExecutionService.findExecutionIdsInLaunch(List.of(1L, 2L), launchId))
        .thenReturn(List.of(1L, 2L));
    doThrow(new RuntimeException("Database error")).when(tmsTestCaseExecutionService)
        .deleteTestCaseExecutionFromLaunch(projectId, launchId, 1L);

    assertThrows(RuntimeException.class,
        () -> sut.batchDeleteTestCaseExecutions(projectId, launchId, rq));
    verify(tmsTestCaseExecutionService, never())
        .deleteTestCaseExecutionFromLaunch(projectId, launchId, 2L);
  }

  @Test
  void batchDeleteManualLaunches_ShouldDeleteEachLaunchInOwnTransactionAndRecordFailures() {
    var failingLaunch = new Launch();
    failingLaunch.setId(101L);
    failingLaunch.setProjectId(projectId);
    when(membershipDetails.getProjectId()).thenReturn(projectId);
    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));
    when(launchRepository.findManualLaunchByIdAndProjectId(101L, projectId))
        .thenReturn(Optional.of(failingLaunch));
    when(launchRepository.findManualLaunchByIdAndProjectId(102L, projectId))
        .thenReturn(Optional.empty());
    lenient().doThrow(new RuntimeException("Delete failed"))
        .when(deleteLaunchHandler).deleteLaunch(101L, membershipDetails, user);

    sut.batchDeleteManualLaunches(membershipDetails,
        new BatchDeleteManualLaunchesRQ(List.of(launchId, 101L, 102L)), user);

    // one transaction per launch: two committed, the failing one rolled back
    verify(transactionManager, times(3)).getTransaction(any());
    verify(transactionManager, times(2)).commit(any());
    verify(transactionManager, times(1)).rollback(any());
    verify(tmsManualLaunchMapper).convertToBatchDeleteResponse(
        eq(List.of(launchId, 101L, 102L)), eq(List.of(launchId)),
        argThat(errors -> errors.size() == 2
            && "Delete failed".equals(errors.get(0).getErrorMessage())
            && "Manual Launch not found in project".equals(errors.get(1).getErrorMessage())));
  }

  // -------------------------------------------------------------------------
  // ADD TEST CASE TO LAUNCH
  // -------------------------------------------------------------------------

  @Test
  void addTestCaseToLaunch_WhenValid_ShouldAddExecution() {
    AddTestCaseToLaunchRQ rq = new AddTestCaseToLaunchRQ();
    rq.setTestCaseId(testCaseId);

    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));
    when(tmsTestCaseService.existsById(projectId, testCaseId)).thenReturn(true);
    when(tmsTestCaseExecutionService.addTestCaseToLaunch(projectId, launch, testCaseId))
        .thenReturn(true);

    var result = sut.addTestCaseToLaunch(projectId, launchId, rq);

    verify(launchRepository).findManualLaunchByIdAndProjectId(launchId, projectId);
    verify(tmsTestCaseService).existsById(projectId, testCaseId);
    verify(tmsTestCaseExecutionService).addTestCaseToLaunch(projectId, launch, testCaseId);
    assertEquals(BatchTestCaseOperationResultRS.ofAdd(List.of(testCaseId), List.of(), List.of()),
        result);
  }

  @Test
  void addTestCaseToLaunch_WhenTestCaseNotFound_ShouldThrowBadRequest() {
    AddTestCaseToLaunchRQ rq = new AddTestCaseToLaunchRQ();
    rq.setTestCaseId(testCaseId);
  
    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));
    when(tmsTestCaseService.existsById(projectId, testCaseId)).thenReturn(false);
  
    var exception = assertThrows(ReportPortalException.class,
        () -> sut.addTestCaseToLaunch(projectId, launchId, rq));
    assertEquals(BAD_REQUEST_ERROR, exception.getErrorType());
  
    verify(tmsTestCaseExecutionService, never()).addTestCaseToLaunch(anyLong(), any(), anyLong());
  }
  
  @Test
  void addTestCaseToLaunch_WhenAlreadyInLaunch_ShouldSkipIt() {
    AddTestCaseToLaunchRQ rq = new AddTestCaseToLaunchRQ();
    rq.setTestCaseId(testCaseId);

    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));
    when(tmsTestCaseService.existsById(projectId, testCaseId)).thenReturn(true);
    // the execution service found it in the launch (also when a concurrent request just added it)
    when(tmsTestCaseExecutionService.addTestCaseToLaunch(projectId, launch, testCaseId))
        .thenReturn(false);

    var result = sut.addTestCaseToLaunch(projectId, launchId, rq);

    assertEquals(1, result.getTotalCount());
    assertEquals(0, result.getSuccessCount());
    assertEquals(1, result.getSkippedCount());
    assertEquals(0, result.getFailureCount());
    assertEquals(List.of(testCaseId), result.getSkippedTestCaseIds());
  }

  // -------------------------------------------------------------------------
  // ADD BY FOLDER
  // -------------------------------------------------------------------------

  @Test
  void create_WithFolderIds_ShouldAddFolderTestCasesInsteadOfWholePlan() {
    TmsManualLaunchTestPlanRQ planRQ = new TmsManualLaunchTestPlanRQ();
    planRQ.setId(testPlanId);
    createLaunchRQ.setTestPlan(planRQ);
    createLaunchRQ.setFolderIds(List.of(7L));

    when(tmsFolderTestCaseResolver.resolveForLaunch(projectId, List.of(7L))).thenReturn(List.of(10L, 20L));
    when(tmsManualLaunchMapper.convertFromCreateTmsManualLaunchRQ(projectId, user, createLaunchRQ))
        .thenReturn(launch);
    when(launchRepository.save(launch)).thenReturn(launch);
    var batchResult = successResult(List.of(10L, 20L));
    when(tmsTestCaseExecutionService.addTestCasesToLaunch(projectId, launch, List.of(10L, 20L)))
        .thenReturn(batchResult);
    when(tmsManualLaunchMapper.convertToCreateTmsManualLaunchRS(launch, batchResult))
        .thenReturn(createLaunchRS);

    sut.create(projectId, user, createLaunchRQ);

    verify(tmsTestPlanService, never()).getTestCaseIdsAddedToPlan(anyLong(), any());
    verify(tmsTestCaseExecutionService).addTestCasesToLaunch(projectId, launch, List.of(10L, 20L));
  }

  @Test
  void create_WithSelection_ShouldAddSelectedTestCasesInsteadOfWholePlan() {
    TmsManualLaunchTestPlanRQ planRQ = new TmsManualLaunchTestPlanRQ();
    planRQ.setId(testPlanId);
    createLaunchRQ.setTestPlan(planRQ);
    var selection = TmsBatchSelectionRQ.builder().selectAll(true).build();
    createLaunchRQ.setSelection(selection);

    when(tmsTestCaseSelectionResolver.resolveForLaunch(projectId, selection))
        .thenReturn(List.of(10L, 20L));
    when(tmsManualLaunchMapper.convertFromCreateTmsManualLaunchRQ(projectId, user, createLaunchRQ))
        .thenReturn(launch);
    when(launchRepository.save(launch)).thenReturn(launch);

    sut.create(projectId, user, createLaunchRQ);

    verify(tmsTestPlanService, never()).getTestCaseIdsAddedToPlan(anyLong(), any());
    verifyNoInteractions(tmsFolderTestCaseResolver);
    verify(tmsTestCaseExecutionService).addTestCasesToLaunch(projectId, launch, List.of(10L, 20L));
  }

  @Test
  void addTestCasesToLaunch_WithSelection_ShouldSkipTestCasesAlreadyInLaunch() {
    var selection = TmsBatchSelectionRQ.builder().selectAll(true).build();
    var request = BatchAddTestCasesToLaunchRQ.builder().selection(selection).build();
    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));
    when(tmsTestCaseSelectionResolver.resolveForLaunch(projectId, selection))
        .thenReturn(List.of(10L, 20L));
    // the execution service skips 10 as already in the launch, like a folder test case
    var batchResult = BatchTestCaseOperationResultRS.ofAdd(List.of(20L), List.of(10L), List.of());
    when(tmsTestCaseExecutionService.addTestCasesToLaunch(projectId, launch, List.of(10L, 20L)))
        .thenReturn(batchResult);

    assertEquals(batchResult, sut.addTestCasesToLaunch(projectId, launchId, request));
    verifyNoInteractions(tmsFolderTestCaseResolver);
  }

  @Test
  void create_WithEmptyFolder_ShouldNotFallBackToWholePlan() {
    TmsManualLaunchTestPlanRQ planRQ = new TmsManualLaunchTestPlanRQ();
    planRQ.setId(testPlanId);
    createLaunchRQ.setTestPlan(planRQ);
    createLaunchRQ.setFolderIds(List.of(7L));

    when(tmsFolderTestCaseResolver.resolveForLaunch(projectId, List.of(7L))).thenReturn(List.of());
    when(tmsManualLaunchMapper.convertFromCreateTmsManualLaunchRQ(projectId, user, createLaunchRQ))
        .thenReturn(launch);
    when(launchRepository.save(launch)).thenReturn(launch);

    sut.create(projectId, user, createLaunchRQ);

    verify(tmsTestPlanService, never()).getTestCaseIdsAddedToPlan(anyLong(), any());
    verify(tmsTestCaseExecutionService).addTestCasesToLaunch(projectId, launch, List.of());
  }

  @Test
  void create_WhenFolderResolutionFails_ShouldNotSaveLaunch() {
    createLaunchRQ.setFolderIds(List.of(7L));

    when(tmsFolderTestCaseResolver.resolveForLaunch(projectId, List.of(7L)))
        .thenThrow(new ReportPortalException(BAD_REQUEST_ERROR, "limit"));

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.create(projectId, user, createLaunchRQ));
    assertEquals(BAD_REQUEST_ERROR, exception.getErrorType());

    verify(launchRepository, never()).save(any());
    verifyNoInteractions(tmsTestCaseExecutionService);
  }

  @Test
  void addTestCasesToLaunch_WithFolderIds_ShouldAddFolderTestCasesNotGivenExplicitly() {
    var request = BatchAddTestCasesToLaunchRQ.builder()
        .testCaseIds(List.of(5L))
        .folderIds(List.of(7L))
        .build();

    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));
    when(tmsFolderTestCaseResolver.resolveForLaunch(projectId, List.of(7L)))
        .thenReturn(List.of(5L, 10L, 20L, 30L));
    // the execution service skips 10 as already in the launch, like an explicit id
    var batchResult = BatchTestCaseOperationResultRS.ofAdd(List.of(5L, 20L, 30L), List.of(10L),
        List.of());
    when(tmsTestCaseExecutionService.addTestCasesToLaunch(projectId, launch,
        List.of(5L, 10L, 20L, 30L))).thenReturn(batchResult);

    assertEquals(batchResult, sut.addTestCasesToLaunch(projectId, launchId, request));
  }

  @Test
  void addTestCasesToLaunch_WithoutFolderIds_ShouldPassExplicitIdsUnchanged() {
    var request = BatchAddTestCasesToLaunchRQ.builder().testCaseIds(List.of(5L, 6L)).build();
    var batchResult = successResult(List.of(5L, 6L));

    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));
    when(tmsTestCaseExecutionService.addTestCasesToLaunch(projectId, launch, List.of(5L, 6L)))
        .thenReturn(batchResult);

    assertEquals(batchResult, sut.addTestCasesToLaunch(projectId, launchId, request));
  }

  @Test
  void createWithExplicitIdsOverLaunchLimitThrowsBadRequestAndSavesNoLaunch() {
    createLaunchRQ.setTestCaseIds(List.of(1L, 2L, 3L, 4L, 5L, 6L));
    when(tmsFolderTestCaseResolver.resolveForLaunch(projectId, null)).thenReturn(List.of());

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.create(projectId, user, createLaunchRQ));

    assertEquals(BAD_REQUEST_ERROR, exception.getErrorType());
    assertTrue(exception.getMessage().contains("Request contains 6 test cases, the limit per request is 5"));
    verify(launchRepository, never()).save(any());
    verifyNoInteractions(tmsTestCaseExecutionService);
  }

  @Test
  void addTestCasesToLaunchWithIdsAndFoldersOverLaunchLimitTogetherThrowsBadRequest() {
    // the folder alone is at the limit, one more explicit id goes over it
    var request = BatchAddTestCasesToLaunchRQ.builder()
        .testCaseIds(List.of(6L))
        .folderIds(List.of(7L))
        .build();
    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));
    when(tmsFolderTestCaseResolver.resolveForLaunch(projectId, List.of(7L)))
        .thenReturn(List.of(1L, 2L, 3L, 4L, 5L));

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.addTestCasesToLaunch(projectId, launchId, request));

    assertEquals(BAD_REQUEST_ERROR, exception.getErrorType());
    assertTrue(exception.getMessage().contains("Request contains 6 test cases, the limit per request is 5"));
    verifyNoInteractions(tmsTestCaseExecutionService);
  }

  @Test
  void addTestCasesToLaunchWithIdsRepeatingFolderTestCasesAtLaunchLimitAdds() {
    // duplicates are counted once: 5 distinct test cases are within the limit
    var request = BatchAddTestCasesToLaunchRQ.builder()
        .testCaseIds(List.of(1L, 2L, 2L))
        .folderIds(List.of(7L))
        .build();
    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));
    when(tmsFolderTestCaseResolver.resolveForLaunch(projectId, List.of(7L)))
        .thenReturn(List.of(1L, 2L, 3L, 4L, 5L));
    when(tmsTestCaseExecutionService.addTestCasesToLaunch(projectId, launch,
        List.of(1L, 2L, 2L, 3L, 4L, 5L)))
        .thenReturn(successResult(List.of(1L, 2L, 3L, 4L, 5L)));

    var result = sut.addTestCasesToLaunch(projectId, launchId, request);

    assertEquals(5, result.getSuccessCount());
  }

  @Test
  void addTestCasesToLaunchWithExplicitIdsOverLaunchLimitThrowsBadRequest() {
    var request = BatchAddTestCasesToLaunchRQ.builder()
        .testCaseIds(List.of(1L, 2L, 3L, 4L, 5L, 6L))
        .build();
    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.of(launch));
    when(tmsFolderTestCaseResolver.resolveForLaunch(projectId, null)).thenReturn(List.of());

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.addTestCasesToLaunch(projectId, launchId, request));

    assertEquals(BAD_REQUEST_ERROR, exception.getErrorType());
    verifyNoInteractions(tmsTestCaseExecutionService);
  }

  @Test
  void addTestCasesToLaunch_WhenLaunchNotFound_ShouldNotResolveFolders() {
    var request = BatchAddTestCasesToLaunchRQ.builder().folderIds(List.of(7L)).build();

    when(launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId))
        .thenReturn(Optional.empty());

    assertThrows(ReportPortalException.class,
        () -> sut.addTestCasesToLaunch(projectId, launchId, request));
    verifyNoInteractions(tmsFolderTestCaseResolver);
  }

  private static BatchTestCaseOperationResultRS successResult(List<Long> testCaseIds) {
    return BatchTestCaseOperationResultRS.builder()
        .totalCount(testCaseIds.size())
        .successCount(testCaseIds.size())
        .failureCount(0)
        .successTestCaseIds(testCaseIds)
        .errors(List.of())
        .build();
  }

  // -------------------------------------------------------------------------
  // COMMENTS
  // -------------------------------------------------------------------------

  @Test
  void putTestCaseExecutionComment_WhenValid_ShouldUpdateComment() {
    long executionId = 400L;
    TmsTestCaseExecutionCommentRQ commentRQ = new TmsTestCaseExecutionCommentRQ();
    commentRQ.setComment("New comment");
    TmsTestCaseExecutionCommentRS commentRS = new TmsTestCaseExecutionCommentRS();
  
    when(launchRepository.existsByIdAndProjectId(launchId, projectId)).thenReturn(true);
    when(tmsTestCaseExecutionService.putTestCaseExecutionComment(projectId, launchId, executionId,
        commentRQ))
        .thenReturn(commentRS);
  
    var result = sut.putTestCaseExecutionComment(projectId, launchId, executionId, commentRQ);
  
    assertNotNull(result);
    verify(launchRepository).existsByIdAndProjectId(launchId, projectId);
    verify(tmsTestCaseExecutionService).putTestCaseExecutionComment(projectId, launchId,
        executionId, commentRQ);
  }
  
  @Test
  void patchTestCaseExecutionComment_WhenValid_ShouldUpdateComment() {
    long executionId = 400L;
    TmsTestCaseExecutionCommentRQ commentRQ = new TmsTestCaseExecutionCommentRQ();
    commentRQ.setComment("Patched comment");
    TmsTestCaseExecutionCommentRS commentRS = new TmsTestCaseExecutionCommentRS();
  
    when(launchRepository.existsByIdAndProjectId(launchId, projectId)).thenReturn(true);
    when(tmsTestCaseExecutionService.patchTestCaseExecutionComment(projectId, launchId, executionId,
        commentRQ))
        .thenReturn(commentRS);
  
    var result = sut.patchTestCaseExecutionComment(projectId, launchId, executionId, commentRQ);
  
    assertNotNull(result);
    verify(launchRepository).existsByIdAndProjectId(launchId, projectId);
    verify(tmsTestCaseExecutionService).patchTestCaseExecutionComment(projectId, launchId,
        executionId, commentRQ);
  }

  @Test
  void deleteTestCaseExecutionComment_WhenLaunchNotBelongsToProject_ShouldThrowException() {
    long executionId = 400L;
    when(launchRepository.existsByIdAndProjectId(launchId, projectId)).thenReturn(false);
  
    var exception = assertThrows(ReportPortalException.class,
        () -> sut.deleteTestCaseExecutionComment(projectId, launchId, executionId));
  
    assertEquals(LAUNCH_NOT_FOUND, exception.getErrorType());
    verify(tmsTestCaseExecutionService, never()).deleteTestCaseExecutionComment(anyLong(), anyLong(), anyLong());
  }
}
