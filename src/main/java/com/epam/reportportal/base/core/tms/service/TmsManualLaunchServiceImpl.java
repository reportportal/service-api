package com.epam.reportportal.base.core.tms.service;

import static com.epam.reportportal.base.core.launch.attribute.AttributeHandler.RETENTION_POLICY_KEY;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.BAD_REQUEST_ERROR;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.NOT_FOUND;

import com.epam.reportportal.base.core.item.TestItemService;
import com.epam.reportportal.base.core.launch.DeleteLaunchHandler;
import com.epam.reportportal.base.core.launch.attribute.impl.RetentionPolicyAttributeHandler;
import com.epam.reportportal.base.core.tms.TmsExecutionStatus;
import com.epam.reportportal.base.core.tms.TmsTestCasePriority;
import com.epam.reportportal.base.core.tms.dto.AddTestCaseToLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.CreateTmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.CreateTmsManualLaunchRS;
import com.epam.reportportal.base.core.tms.dto.DuplicateTmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.TmsLaunchTestCaseFilterRQ;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchRS;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchTestCaseCountRS;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionCommentRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionCommentRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestPlanAttributeRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchAddTestCasesToLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteManualLaunchesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteTestCaseExecutionError;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteTestCaseExecutionsRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteTestCaseExecutionsResultRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchManualLaunchOperationError;
import com.epam.reportportal.base.core.tms.dto.batch.BatchManualLaunchOperationResultRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationResultRS;
import com.epam.reportportal.base.core.tms.dto.batch.TmsTestCaseSourcesOrSelection;
import com.epam.reportportal.base.core.tms.mapper.TmsManualLaunchMapper;
import com.epam.reportportal.base.core.user.GetUserHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseExecutionRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.filterable.TmsManualLaunchFilterableRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.LaunchTypeEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsQuickLaunch;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.Page;
import com.epam.reportportal.base.reporting.ItemAttributesRQ;
import com.epam.reportportal.base.util.OffsetRequest;
import com.epam.reportportal.base.ws.converter.PagedResourcesAssembler;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Service implementation for managing TMS Manual Launches.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TmsManualLaunchServiceImpl implements TmsManualLaunchService {

  private static final String LAUNCH_NOT_FOUND_BY_ID = "Launch with id: %d for project: %d";
  private static final String TEST_CASE_EXECUTION_IN_LAUNCH =
      "Test Case execution: %d for Launch: %d";
  private static final String TEST_CASE_NOT_FOUND_BY_ID = "Test case with id: %d for project: %d";
  private static final String TOO_MANY_TEST_CASES =
      "Request contains %d test cases, the limit per request is %d";
  private static final String QUICK_LAUNCH_NAME_CHANGE =
      "The name of the Quick launch: %d cannot be changed";
  private static final String QUICK_LAUNCH_TEST_PLAN_CHANGE =
      "The test plan of the Quick launch: %d cannot be changed";
  private static final String TEST_PLAN_ID_WITH_NEW_PLAN_FIELDS =
      "Test plan must have either an id or the fields of a new test plan, not both";
  private static final String QUICK_LAUNCH_CANNOT_BE_DUPLICATED =
      "Quick launch %d cannot be duplicated";
  // Placeholder for an IN list that is not applied: an empty IN list is not valid SQL
  private static final List<String> NOT_FILTERED = List.of("");
  private static final String NEW_TEST_PLAN_WITHOUT_NAME = "New test plan must have a name";
  private static final String NEW_TEST_PLAN_WITHOUT_MILESTONE =
      "New test plan must have a milestone";
  private static final String NEW_TEST_PLAN_INVALID_ATTRIBUTE =
      "Every attribute of a new test plan must have an id or a key";

  private final LaunchRepository launchRepository;
  private final TmsManualLaunchFilterableRepository tmsManualLaunchFilterableRepository;
  private final TmsManualLaunchMapper tmsManualLaunchMapper;
  private final TmsManualLaunchAttributeService tmsManualLaunchAttributeService;
  private final TestItemService testItemService;
  private final DeleteLaunchHandler deleteLaunchHandler;
  private final TestFolderItemServiceImpl testFolderItemService;
  private final TmsStepExecutionService tmsStepExecutionService;
  private final GetUserHandler getUserHandler;
  private final TmsTestPlanService tmsTestPlanService;
  private final RetentionPolicyAttributeHandler retentionPolicyAttributeHandler;
  private final TmsFolderTestCaseResolver tmsFolderTestCaseResolver;
  private final TmsTestCaseExecutionRepository tmsTestCaseExecutionRepository;
  private final TmsAddTestCasesLimits tmsAddTestCasesLimits;
  private final TmsTestCaseSelectionResolver tmsTestCaseSelectionResolver;
  private final TmsTestCaseExecutionSelectionResolver tmsTestCaseExecutionSelectionResolver;

  private TmsTestCaseExecutionService tmsTestCaseExecutionService;
  private TmsTestCaseService tmsTestCaseService;
  private TransactionTemplate requiresNewTransactionTemplate;

  @Autowired
  public void setTmsTestCaseExecutionService(
      TmsTestCaseExecutionService tmsTestCaseExecutionService) {
    this.tmsTestCaseExecutionService = tmsTestCaseExecutionService;
  }

  @Autowired
  public void setTmsTestCaseService(
      TmsTestCaseService tmsTestCaseService) {
    this.tmsTestCaseService = tmsTestCaseService;
  }

  @Autowired
  public void setTransactionManager(PlatformTransactionManager transactionManager) {
    this.requiresNewTransactionTemplate = new TransactionTemplate(transactionManager);
    this.requiresNewTransactionTemplate.setPropagationBehavior(
        TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  @Override
  @Transactional
  public CreateTmsManualLaunchRS create(Long projectId, ReportPortalUser user,
      CreateTmsManualLaunchRQ request) {
    return createLaunch(projectId, user, request, null);
  }

  @Override
  @Transactional
  public CreateTmsManualLaunchRS duplicate(Long projectId, ReportPortalUser user, Long launchId,
      DuplicateTmsManualLaunchRQ request) {
    var sourceLaunch = launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId)
        .orElseThrow(() -> new ReportPortalException(
            NOT_FOUND, LAUNCH_NOT_FOUND_BY_ID.formatted(launchId, projectId)));
    if (TmsQuickLaunch.isQuickLaunch(sourceLaunch)) {
      throw new ReportPortalException(BAD_REQUEST_ERROR,
          QUICK_LAUNCH_CANNOT_BE_DUPLICATED.formatted(launchId));
    }

    var testCaseIds = findTestCaseIdsToCopy(launchId, request.getTestCaseFilter());
    var createRequest = CreateTmsManualLaunchRQ.builder()
        .name(request.getName())
        .description(request.getDescription())
        .attributes(request.getAttributes())
        .testPlan(request.getTestPlan())
        .build();
    log.debug("Duplicating manual launch: {} with {} test cases in project: {}", launchId,
        testCaseIds.size(), projectId);
    return createLaunch(projectId, user, createRequest, testCaseIds);
  }

  @Override
  @Transactional(readOnly = true)
  public TmsManualLaunchTestCaseCountRS countTestCases(Long projectId, Long launchId) {
    if (launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId).isEmpty()) {
      throw new ReportPortalException(NOT_FOUND,
          LAUNCH_NOT_FOUND_BY_ID.formatted(launchId, projectId));
    }
    var statuses = new EnumMap<TmsExecutionStatus, Long>(TmsExecutionStatus.class);
    Arrays.stream(TmsExecutionStatus.values()).forEach(status -> statuses.put(status, 0L));
    tmsTestCaseExecutionRepository.findTestCaseExecutionCountsByLaunchId(launchId).stream()
        .filter(row -> row.getStatus() != null && row.getCount() != null)
        .forEach(row -> findEnum(TmsExecutionStatus.class, row.getStatus())
            .ifPresent(status -> statuses.merge(status, row.getCount(), Long::sum)));

    var priorities = new EnumMap<TmsTestCasePriority, Long>(TmsTestCasePriority.class);
    Arrays.stream(TmsTestCasePriority.values()).forEach(priority -> priorities.put(priority, 0L));
    tmsTestCaseExecutionRepository.countByLaunchIdGroupByPriority(launchId)
        .forEach(row -> findEnum(TmsTestCasePriority.class, row.getPriority())
            .ifPresent(priority -> priorities.merge(priority, row.getCount(), Long::sum)));

    return TmsManualLaunchTestCaseCountRS.builder()
        .statuses(statuses)
        .priorities(priorities)
        .build();
  }

  /**
   * Creates a manual launch. Without {@code copiedTestCaseIds} the test cases come from the request:
   * its IDs and folders, or the whole test plan when both are empty. With them, exactly these test
   * cases are added, so an empty list gives an empty launch.
   */
  private CreateTmsManualLaunchRS createLaunch(Long projectId, ReportPortalUser user,
      CreateTmsManualLaunchRQ request, List<Long> copiedTestCaseIds) {
    log.debug("Creating manual launch for project: {}", projectId);
    request.setAttributes(withoutQuickLaunchMarker(request.getAttributes()));

    validateTestPlan(request.getTestPlan());
    if (request.getTestPlan() != null && request.getTestPlan().getId() != null) {
      tmsTestPlanService.verifyTestPlanExists(projectId, request.getTestPlan().getId());
    }
    var folderTestCaseIds = resolveFolderOrSelectionTestCaseIds(projectId, request);
    checkLaunchLimit(copiedTestCaseIds != null ? copiedTestCaseIds : request.getTestCaseIds(),
        folderTestCaseIds);

    // A new test plan is created in the same transaction: if the launch fails, the plan is rolled back
    var testPlanId = resolveTestPlanId(projectId, request.getTestPlan());

    // Create Launch entity
    var launch = tmsManualLaunchMapper.convertFromCreateTmsManualLaunchRQ(projectId, user, request);
    launch.setTestPlanId(testPlanId);
    launch.setLaunchType(LaunchTypeEnum.MANUAL);
    launch.setStatus(StatusEnum.IN_PROGRESS);

    // Persist launch first so attributes can reference its ID
    launch = launchRepository.save(launch);
    launchRepository.refresh(launch);

    // Create attributes if present
    if (CollectionUtils.isNotEmpty(request.getAttributes())) {
      tmsManualLaunchAttributeService.createAttributes(launch, request.getAttributes());
    }
    retentionPolicyAttributeHandler.handleLaunchStart(launch);

    launch = launchRepository.save(launch);

    // Add test cases to launch if present; the whole test plan only when no ids, folders or selection
    var addTestCasesResult = copiedTestCaseIds != null
        ? tmsTestCaseExecutionService.addTestCasesToLaunch(projectId, launch, copiedTestCaseIds)
        : CollectionUtils.isEmpty(request.getTestCaseIds()) && CollectionUtils.isEmpty(
            request.getFolderIds()) && request.getSelection() == null
            ? tmsTestCaseExecutionService.addTestCasesToLaunch(projectId, launch,
                resolveTestCaseIdsToAdd(projectId, request.getTestCaseIds(), testPlanId))
            : addTestCasesToLaunch(projectId, launch, request.getTestCaseIds(), folderTestCaseIds);

    log.debug("Created manual launch with ID: {} for project: {}", launch.getId(), projectId);

    return tmsManualLaunchMapper.convertToCreateTmsManualLaunchRS(launch, addTestCasesResult);
  }

  @Override
  @Transactional(readOnly = true)
  public TmsManualLaunchRS getById(long projectId, Long launchId) {
    log.debug("Getting manual launch by ID: {} for project: {}", launchId, projectId);

    var launch = launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId)
        .orElseThrow(() -> new ReportPortalException(
            NOT_FOUND, LAUNCH_NOT_FOUND_BY_ID.formatted(launchId, projectId))
        );

    // Get execution statistic
    var testCaseExecutionStatistic = tmsTestCaseExecutionService.getTestCaseExecutionStatistic(
        launchId);

    // Get user and test plan maps
    var user = getUserHandler.getUserById(launch.getUserId());
    var testPlan = launch.getTestPlanId() != null
        ? tmsTestPlanService.getEntityById(projectId, launch.getTestPlanId())
        : null;

    return tmsManualLaunchMapper.convert(launch, testCaseExecutionStatistic, user, testPlan);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<TmsManualLaunchRS> getManualLaunches(long projectId, Filter filter,
      Pageable pageable) {
    log.debug("Getting manual launches for project: {}", projectId);

    var launchesPage = tmsManualLaunchFilterableRepository.findByProjectIdAndFilter(
        projectId, filter, pageable
    );

    if (launchesPage.getContent().isEmpty()) {
      return PagedResourcesAssembler
          .<TmsManualLaunchRS>pageConverter()
          .apply(new PageImpl<>(Collections.emptyList(), pageable, 0));
    }

    var launches = launchesPage.getContent();
    var launchIds = launches
        .stream()
        .map(Launch::getId)
        .collect(Collectors.toList());

    // Collect unique user IDs and test plan IDs
    var userIds = launches
        .stream()
        .map(Launch::getUserId)
        .filter(Objects::nonNull)
        .toList();

    var testPlanIds = launches
        .stream()
        .map(Launch::getTestPlanId)
        .filter(Objects::nonNull)
        .toList();

    // Get maps from services
    var userMap = getUserHandler.getUserMap(userIds);
    var testPlanMap = tmsTestPlanService.getTestPlanMap(projectId, testPlanIds);
    var testCaseExecutionStatistics =
        tmsTestCaseExecutionService.getTestCaseExecutionStatistic(launchIds);

    // Convert to response DTOs
    var launchResponses = launches.stream()
        .map(launch -> tmsManualLaunchMapper.convert(
            launch,
            testCaseExecutionStatistics.get(launch.getId()),
            userMap.get(launch.getUserId()),
            testPlanMap.get(launch.getTestPlanId())
        ))
        .collect(Collectors.toList());

    return PagedResourcesAssembler
        .<TmsManualLaunchRS>pageConverter()
        .apply(new PageImpl<>(launchResponses, pageable, launchesPage.getTotalElements()));
  }

  @Override
  @Transactional
  public void delete(MembershipDetails membershipDetails, Long launchId, ReportPortalUser user) {
    var projectId = membershipDetails.getProjectId();
    log.debug("Deleting manual launch: {} for project: {}", launchId, projectId);

    var launch = launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId)
        .orElseThrow(() -> new ReportPortalException(
            NOT_FOUND, LAUNCH_NOT_FOUND_BY_ID.formatted(launchId, projectId))
        );

    deleteManualLaunch(membershipDetails, launch, user);

    log.debug("Deleted manual launch: {} for project: {}", launchId, projectId);
  }

  private void deleteManualLaunch(MembershipDetails membershipDetails, Launch launch,
      ReportPortalUser user) {
    var projectId = membershipDetails.getProjectId();
    var launchId = launch.getId();

    if (StatusEnum.IN_PROGRESS.equals(launch.getStatus())) {
      launch.setStatus(StatusEnum.INTERRUPTED);
      launchRepository.save(launch);
    }

    // Delete tms step executions
    tmsStepExecutionService.deleteByLaunchId(launchId);

    // Delete test case executions (includes launch-test case associations)
    tmsTestCaseExecutionService.deleteByLaunchId(launchId);

    // Delete test folder item associations
    testFolderItemService.deleteByLaunchId(launchId);

    // Delete test items
    testItemService.deleteByLaunchId(projectId,
        launchId); //TODO check if that is required ( potential CASCADE REMOVAL)

    // Delete launch
    deleteLaunchHandler.deleteLaunch(launchId, membershipDetails, user);
  }

  @Override
  @Transactional
  public TmsManualLaunchRS patch(long projectId, ReportPortalUser user, Long launchId,
      TmsManualLaunchRQ request) {
    log.debug("Patching manual launch: {} for project: {}", launchId, projectId);

    var existingLaunch = launchRepository
        .findManualLaunchByIdAndProjectId(launchId, projectId)
        .orElseThrow(() -> new ReportPortalException(
            NOT_FOUND, LAUNCH_NOT_FOUND_BY_ID.formatted(launchId, projectId))
        );

    if (TmsQuickLaunch.isQuickLaunch(existingLaunch)) {
      verifyQuickLaunchPatch(existingLaunch, request);
    }
    request.setAttributes(withoutQuickLaunchMarker(request.getAttributes()));

    validateTestPlan(request.getTestPlan());
    if (request.getTestPlan() != null && request.getTestPlan().getId() != null) {
      tmsTestPlanService.verifyTestPlanExists(projectId, request.getTestPlan().getId());
    }
    checkLaunchLimit(request.getTestCaseIds(), List.of());

    final var previousTestPlanId = existingLaunch.getTestPlanId();

    // Patch launch fields
    tmsManualLaunchMapper.patch(existingLaunch, request);
    if (request.getTestPlan() != null) {
      // An empty test plan unlinks the launch; the coverage rows of the previous plan are kept
      existingLaunch.setTestPlanId(resolveTestPlanId(projectId, request.getTestPlan()));
    }
    existingLaunch = launchRepository.save(existingLaunch);

    if (request.getAttributes() != null) {
      tmsManualLaunchAttributeService.updateAttributes(existingLaunch, request.getAttributes());
      if (hasRetentionPolicy(request.getAttributes())) {
        retentionPolicyAttributeHandler.handleLaunchUpdate(existingLaunch, user);
        existingLaunch = launchRepository.save(existingLaunch);
      }
    }

    // Add test cases if present (don't remove existing ones)
    if (CollectionUtils.isNotEmpty(request.getTestCaseIds())) {
      tmsTestCaseExecutionService.addTestCasesToLaunch(projectId, existingLaunch,
          request.getTestCaseIds());
    }

    // The test cases of the launch join the newly linked plan; the same plan is not synced again,
    // so test cases removed from it are not added back on every save
    var testPlanId = existingLaunch.getTestPlanId();
    if (testPlanId != null && !testPlanId.equals(previousTestPlanId)) {
      addLaunchTestCasesToTestPlan(projectId, launchId, testPlanId);
    }

    log.debug("Patched manual launch: {} for project: {}", launchId, projectId);

    return tmsManualLaunchMapper.convert(existingLaunch,
        tmsTestCaseExecutionService.getTestCaseExecutionStatistic(launchId));
  }

  @Override
  @Transactional
  public BatchTestCaseOperationResultRS addTestCaseToLaunch(Long projectId, Long launchId,
      AddTestCaseToLaunchRQ request) {

    // Verify launch exists and belongs to project
    var launch = launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId)
        .orElseThrow(() -> new ReportPortalException(
            NOT_FOUND, LAUNCH_NOT_FOUND_BY_ID.formatted(launchId, projectId))
        );

    var testCaseId = request.getTestCaseId();

    if (!tmsTestCaseService.existsById(projectId, testCaseId)) { // Check if a test case exists
      throw new ReportPortalException(
          BAD_REQUEST_ERROR,
          TEST_CASE_NOT_FOUND_BY_ID.formatted(testCaseId, projectId)
      );
    }

    // Add a test case through execution service (creates execution and test item). A test case
    // already in the launch is skipped, not rejected: the result reports what was really written.
    if (!tmsTestCaseExecutionService.addTestCaseToLaunch(projectId, launch, testCaseId)) {
      return BatchTestCaseOperationResultRS.ofAdd(List.of(), List.of(testCaseId), List.of());
    }

    log.debug("Added test case: {} to launch: {}", testCaseId, launchId);
    return BatchTestCaseOperationResultRS.ofAdd(List.of(testCaseId), List.of(), List.of());
  }

  @Override
  @Transactional
  public BatchTestCaseOperationResultRS addTestCasesToLaunch(Long projectId, Long launchId,
      BatchAddTestCasesToLaunchRQ request) {

    // Verify launch exists and belongs to project
    var launch = launchRepository
        .findManualLaunchByIdAndProjectId(launchId, projectId)
        .orElseThrow(() -> new ReportPortalException(
            NOT_FOUND, LAUNCH_NOT_FOUND_BY_ID.formatted(launchId, projectId))
        );

    var folderTestCaseIds = resolveFolderOrSelectionTestCaseIds(projectId, request);
    checkLaunchLimit(request.getTestCaseIds(), folderTestCaseIds);
    return addTestCasesToLaunch(projectId, launch, request.getTestCaseIds(), folderTestCaseIds);
  }

  /**
   * Test cases of the folders of the request or of its "select all" selection. They are added
   * like folders: those already in the launch are skipped.
   */
  private List<Long> resolveFolderOrSelectionTestCaseIds(Long projectId,
      TmsTestCaseSourcesOrSelection request) {
    return request.getSelection() != null
        ? tmsTestCaseSelectionResolver.resolveForLaunch(projectId, request.getSelection())
        : tmsFolderTestCaseResolver.resolveForLaunch(projectId, request.getFolderIds());
  }

  /**
   * Adds the explicit and the folder-resolved test cases in one pass, so both are treated alike:
   * those already in the launch are skipped, unknown or repeated explicit IDs are errors.
   */
  private BatchTestCaseOperationResultRS addTestCasesToLaunch(Long projectId, Launch launch,
      List<Long> testCaseIds, List<Long> folderTestCaseIds) {
    var explicitTestCaseIds = testCaseIds != null ? testCaseIds : List.<Long>of();
    if (folderTestCaseIds.isEmpty()) {
      return tmsTestCaseExecutionService.addTestCasesToLaunch(projectId, launch,
          explicitTestCaseIds);
    }

    // A folder test case that is also given explicitly is added once, as the explicit one
    var explicitTestCaseIdSet = new HashSet<>(explicitTestCaseIds);
    var testCaseIdsToAdd = new ArrayList<>(explicitTestCaseIds);
    folderTestCaseIds.stream()
        .filter(testCaseId -> !explicitTestCaseIdSet.contains(testCaseId))
        .forEach(testCaseIdsToAdd::add);

    return tmsTestCaseExecutionService.addTestCasesToLaunch(projectId, launch, testCaseIdsToAdd);
  }

  /**
   * Rejects a request that would add more distinct test cases to a launch than
   * {@code rp.tms.add-by-folder.max-test-cases.launch}, counting explicit and folder-resolved IDs
   * together, so the limit cannot be bypassed by sending IDs instead of (or next to) folders.
   */
  private void checkLaunchLimit(List<Long> testCaseIds, List<Long> folderTestCaseIds) {
    var maxTestCases = tmsAddTestCasesLimits.getLaunchMaxTestCases();
    var explicitTestCaseIds = testCaseIds != null ? testCaseIds : List.<Long>of();
    if (explicitTestCaseIds.size() + folderTestCaseIds.size() <= maxTestCases) {
      return;
    }
    var distinctTestCaseIds = new HashSet<>(explicitTestCaseIds);
    distinctTestCaseIds.addAll(folderTestCaseIds);
    if (distinctTestCaseIds.size() > maxTestCases) {
      throw new ReportPortalException(BAD_REQUEST_ERROR,
          TOO_MANY_TEST_CASES.formatted(distinctTestCaseIds.size(), maxTestCases));
    }
  }

  @Override
  @Transactional(readOnly = true)
  public Page<TmsTestCaseExecutionRS> getLaunchTestCaseExecutions(
      Long projectId,
      Long launchId,
      Filter filter,
      OffsetRequest pageable) {

    log.debug("Getting test case executions for launch: {} in project: {}", launchId, projectId);

    // Validate launch belongs to project
    validateLaunchBelongsToProject(launchId, projectId);

    // Delegate to execution service
    return tmsTestCaseExecutionService.findByLaunchIdWithFilter(launchId, filter, pageable);
  }

  @Override
  @Transactional(readOnly = true)
  public TmsTestCaseExecutionRS getTestCaseExecution(
      Long projectId,
      Long launchId,
      Long executionId) {

    log.debug("Getting test case execution: {} for launch: {} in project: {}",
        executionId, launchId, projectId);

    // Validate launch belongs to project
    validateLaunchBelongsToProject(launchId, projectId);

    // Delegate to execution service
    return tmsTestCaseExecutionService.findByIdAndLaunchIdWithDetails(
        executionId,
        launchId
    );
  }

  @Override
  @Transactional
  public void deleteTestCaseExecution(
      Long projectId,
      Long launchId,
      Long executionId) {

    log.debug("Deleting test case execution: {} from launch: {} in project: {}",
        executionId, launchId, projectId);

    // Validate launch belongs to project
    validateLaunchBelongsToProject(launchId, projectId);

    // Verify execution exists before deletion
    if (!tmsTestCaseExecutionService.existsByTestCaseExecutionIdAndLaunchId(executionId,
        launchId)) {
      throw new ReportPortalException(
          NOT_FOUND,
          TEST_CASE_EXECUTION_IN_LAUNCH.formatted(executionId, launchId)
      );
    }

    // Delegate to execution service
    tmsTestCaseExecutionService.deleteTestCaseExecutionFromLaunch(projectId, launchId, executionId);

    log.debug("Test case execution: {} deleted from launch: {} in project: {}",
        executionId, launchId, projectId);
  }

  @Override
  @Transactional
  public BatchDeleteTestCaseExecutionsResultRS batchDeleteTestCaseExecutions(Long projectId,
      Long launchId, BatchDeleteTestCaseExecutionsRQ request) {

    // Validate launch belongs to project
    validateLaunchBelongsToProject(launchId, projectId);

    List<Long> successExecutionIds = new ArrayList<>();
    List<BatchDeleteTestCaseExecutionError> errors = new ArrayList<>();
    var executionIds = tmsTestCaseExecutionSelectionResolver.resolveForDelete(launchId, request);

    // Verify executions exist and belong to launch
    var executionIdsInLaunch = new HashSet<>(
        tmsTestCaseExecutionService.findExecutionIdsInLaunch(executionIds, launchId)
    );

    for (var executionId : executionIds) {
      // A repeated id is reported as not found: it is deleted by its first occurrence
      if (!executionIdsInLaunch.remove(executionId)) {
        errors.add(new BatchDeleteTestCaseExecutionError(
            executionId,
            "Test case execution not found in launch " + launchId
        ));
        continue;
      }

      tmsTestCaseExecutionService.deleteTestCaseExecutionFromLaunch(projectId, launchId,
          executionId);
      successExecutionIds.add(executionId);
    }

    return tmsManualLaunchMapper.convertToBatchDeleteExecutionsResponse(
        executionIds, successExecutionIds, errors
    );
  }

  @Override
  @Transactional(readOnly = true)
  public Page<TmsTestCaseExecutionRS> getTestCaseExecutionsInLaunchForTestCase(
      Long projectId,
      Long launchId,
      Long testCaseId,
      OffsetRequest pageable) {

    log.debug("Getting executions for test case: {} in launch: {} in project: {}",
        testCaseId, launchId, projectId);

    // Validate launch belongs to project
    validateLaunchBelongsToProject(launchId, projectId);

    // Delegate to execution service
    return tmsTestCaseExecutionService.findByTestCaseIdAndLaunchId(testCaseId, launchId, pageable);
  }

  @Override
  @Transactional
  public TmsTestCaseExecutionRS patchTestCaseExecution(
      MembershipDetails membershipDetails,
      Long launchId,
      Long executionId,
      TmsTestCaseExecutionRQ request, ReportPortalUser user) {

    var projectId = membershipDetails.getProjectId();

    log.debug("Patching test case execution: {} in launch: {} in project: {}",
        executionId, launchId, projectId);

    // Validate launch belongs to project
    validateLaunchBelongsToProject(launchId, projectId);

    // Delegate to execution service
    return tmsTestCaseExecutionService.patch(membershipDetails, user, executionId, launchId,
        request);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<TmsTestFolderRS> getLaunchFolders(Long projectId, Long launchId, Filter filter,
      OffsetRequest pageable) {
    log.debug("Getting folders for launch: {} in project: {}", launchId, projectId);

    // Validate launch belongs to project
    validateLaunchBelongsToProject(launchId, projectId);

    // Get unique folders from test case executions
    return testFolderItemService.getSuiteFoldersByLaunch(projectId,
        launchId, filter, pageable
    );
  }

  /**
   * Deletes each launch in its own transaction, so a launch that fails to delete does not roll back
   * the launches deleted before it. Intentionally not transactional.
   */
  @Override
  public BatchManualLaunchOperationResultRS batchDeleteManualLaunches(
      MembershipDetails membershipDetails,
      BatchDeleteManualLaunchesRQ request, ReportPortalUser user) {
    var projectId = membershipDetails.getProjectId();
    log.debug("Batch deleting manual launches for project: {}", projectId);

    List<Long> successLaunchIds = new ArrayList<>();
    List<BatchManualLaunchOperationError> errors = new ArrayList<>();

    var launchIds = request.getLaunchIds();

    // Delete each launch in its own transaction
    for (var launchId : launchIds) {
      Boolean deleted;
      try {
        deleted = requiresNewTransactionTemplate.execute(status -> {
          // Check if launch exists and belongs to project
          var launch = launchRepository.findManualLaunchByIdAndProjectId(launchId, projectId);
          if (launch.isEmpty()) {
            return false;
          }
          deleteManualLaunch(membershipDetails, launch.get(), user);
          return true;
        });
      } catch (RuntimeException e) {
        log.error("Failed to delete launch {} in project {}", launchId, projectId, e);
        errors.add(new BatchManualLaunchOperationError(launchId, e.getMessage()));
        continue;
      }

      if (Boolean.TRUE.equals(deleted)) {
        successLaunchIds.add(launchId);
      } else {
        log.warn("Launch {} not found in project {}", launchId, projectId);
        errors.add(new BatchManualLaunchOperationError(
            launchId,
            "Manual Launch not found in project"
        ));
      }
    }

    log.debug("Batch deleted launches in project: {} - success: {}, failed: {}",
        projectId, successLaunchIds.size(), errors.size());

    return tmsManualLaunchMapper.convertToBatchDeleteResponse(
        launchIds, successLaunchIds, errors
    );
  }

  @Override
  public Optional<Long> getTestPlanIdByLaunchId(Long launchId) {
    return launchRepository.findTestPlanIdById(launchId);
  }

  @Override
  @Transactional
  public TmsTestCaseExecutionCommentRS putTestCaseExecutionComment(Long projectId, Long launchId,
      Long executionId, TmsTestCaseExecutionCommentRQ request) {
    // Validate launch belongs to project
    validateLaunchBelongsToProject(launchId, projectId);

    return tmsTestCaseExecutionService.putTestCaseExecutionComment(
        projectId, launchId, executionId, request
    );
  }

  @Override
  @Transactional
  public TmsTestCaseExecutionCommentRS patchTestCaseExecutionComment(Long projectId, Long launchId,
      Long executionId, TmsTestCaseExecutionCommentRQ request) {
    // Validate launch belongs to project
    validateLaunchBelongsToProject(launchId, projectId);

    return tmsTestCaseExecutionService.patchTestCaseExecutionComment(
        projectId, launchId, executionId, request
    );
  }

  @Override
  @Transactional
  public void deleteTestCaseExecutionComment(Long projectId, Long launchId, Long executionId) {
    // Validate launch belongs to project
    validateLaunchBelongsToProject(launchId, projectId);

    tmsTestCaseExecutionService.deleteTestCaseExecutionComment(projectId, launchId,
        executionId);
  }

  @Override
  @Transactional(readOnly = true)
  public Map<Long, Launch> getEntitiesByIds(Long projectId, List<Long> launchIds) {
    return launchRepository
        .findAllById(launchIds)
        .stream()
        .collect(
            Collectors.toMap(
                Launch::getId, Function.identity()
            )
        );
  }

  /**
   * Resolves test case IDs to add to a new manual launch: explicit IDs from the request, otherwise
   * all test cases of the given test plan, otherwise none (a launch may be created without a test
   * plan).
   */
  private List<Long> resolveTestCaseIdsToAdd(Long projectId, List<Long> testCaseIds,
      Long testPlanId) {
    if (CollectionUtils.isNotEmpty(testCaseIds)) {
      return testCaseIds;
    }
    if (testPlanId == null) {
      return Collections.emptyList();
    }
    return tmsTestPlanService.getTestCaseIdsAddedToPlan(projectId, testPlanId);
  }

  /**
   * The Quick launch keeps its name and its test plan: the name says which test plan it belongs to,
   * and a test plan has only one Quick launch.
   */
  private static void verifyQuickLaunchPatch(Launch launch, TmsManualLaunchRQ request) {
    if (request.getName() != null && !request.getName().equals(launch.getName())) {
      throw new ReportPortalException(BAD_REQUEST_ERROR,
          QUICK_LAUNCH_NAME_CHANGE.formatted(launch.getId()));
    }
    if (request.getTestPlan() != null
        && (request.getTestPlan().hasNewTestPlanFields()
        || !Objects.equals(request.getTestPlan().getId(), launch.getTestPlanId()))) {
      throw new ReportPortalException(BAD_REQUEST_ERROR,
          QUICK_LAUNCH_TEST_PLAN_CHANGE.formatted(launch.getId()));
    }
  }

  /**
   * Finds the test cases of the launch to copy. No filter: all of them. A filter with both groups
   * empty: none. Otherwise a group with nothing in it does not filter.
   */
  private List<Long> findTestCaseIdsToCopy(Long launchId, TmsLaunchTestCaseFilterRQ filter) {
    if (filter == null) {
      return tmsTestCaseExecutionRepository.findTestCaseIdsByLaunchId(launchId).stream()
          .sorted()
          .toList();
    }
    var statuses = namesOf(filter.getStatuses());
    var priorities = namesOf(filter.getPriorities());
    if (statuses.isEmpty() && priorities.isEmpty()) {
      return List.of();
    }
    return tmsTestCaseExecutionRepository.findTestCaseIdsByLaunchIdAndFilter(launchId,
        !statuses.isEmpty(), statuses.isEmpty() ? NOT_FILTERED : statuses,
        !priorities.isEmpty(), priorities.isEmpty() ? NOT_FILTERED : priorities);
  }

  private static List<String> namesOf(List<? extends Enum<?>> values) {
    return values == null ? List.of() : values.stream()
        .filter(Objects::nonNull)
        .map(Enum::name)
        .distinct()
        .toList();
  }

  private static <E extends Enum<E>> Optional<E> findEnum(Class<E> type, String name) {
    return Arrays.stream(type.getEnumConstants())
        .filter(value -> value.name().equalsIgnoreCase(name))
        .findFirst();
  }

  /**
   * Rejects a test plan that has both an id and new-plan fields, or new-plan fields without a name
   * or a milestone, or with an attribute that has neither an id nor a key. An empty test plan (no
   * id, no new-plan fields) is valid: it means no plan.
   */
  private static void validateTestPlan(TmsManualLaunchTestPlanRQ testPlan) {
    if (testPlan == null || !testPlan.hasNewTestPlanFields()) {
      return;
    }
    if (testPlan.getId() != null) {
      throw new ReportPortalException(BAD_REQUEST_ERROR, TEST_PLAN_ID_WITH_NEW_PLAN_FIELDS);
    }
    if (StringUtils.isBlank(testPlan.getName())) {
      throw new ReportPortalException(BAD_REQUEST_ERROR, NEW_TEST_PLAN_WITHOUT_NAME);
    }
    if (testPlan.getMilestoneId() == null) {
      throw new ReportPortalException(BAD_REQUEST_ERROR, NEW_TEST_PLAN_WITHOUT_MILESTONE);
    }
    if (testPlan.getAttributes() != null && testPlan.getAttributes().stream()
        .anyMatch(TmsManualLaunchServiceImpl::isInvalidAttribute)) {
      throw new ReportPortalException(BAD_REQUEST_ERROR, NEW_TEST_PLAN_INVALID_ATTRIBUTE);
    }
  }

  /**
   * Drops the Quick launch marker from the attributes of a client request: only a Quick Run makes
   * a launch the Quick launch of a test plan.
   */
  private static List<ItemAttributesRQ> withoutQuickLaunchMarker(
      List<ItemAttributesRQ> attributes) {
    if (attributes == null) {
      return null;
    }
    return attributes.stream()
        .filter(attribute -> !(attribute.isSystem()
            && TmsQuickLaunch.ATTRIBUTE_KEY.equals(attribute.getKey())))
        .collect(Collectors.toList());
  }

  /**
   * An attribute references an existing one by id or names one by key (as
   * {@code ItemAttributeMapper.isValidAttribute}); anything else would fail later with 500.
   */
  private static boolean isInvalidAttribute(TmsTestPlanAttributeRQ attribute) {
    return attribute == null
        || (attribute.getId() == null && StringUtils.isBlank(attribute.getKey()));
  }

  /**
   * Returns the ID of the test plan to link the launch to: the given existing plan, a new plan
   * created from the new-plan fields (its milestone is verified by the test plan service), or null
   * for no plan. The request must be validated with {@link #validateTestPlan} first.
   */
  private Long resolveTestPlanId(Long projectId, TmsManualLaunchTestPlanRQ testPlan) {
    if (testPlan == null) {
      return null;
    }
    if (testPlan.getId() != null || !testPlan.hasNewTestPlanFields()) {
      return testPlan.getId();
    }
    var testPlanRq = new TmsTestPlanRQ();
    testPlanRq.setName(testPlan.getName().trim());
    testPlanRq.setDescription(testPlan.getDescription());
    testPlanRq.setMilestoneId(testPlan.getMilestoneId());
    testPlanRq.setAttributes(testPlan.getAttributes());
    var testPlanId = tmsTestPlanService.create(projectId, testPlanRq).getId();
    log.debug("Created test plan: {} for a manual launch in project: {}", testPlanId, projectId);
    return testPlanId;
  }

  /**
   * Adds the test cases of the launch to the test plan it is linked to, so they count toward the
   * plan's coverage. Test cases already in the plan are skipped.
   */
  private void addLaunchTestCasesToTestPlan(Long projectId, Long launchId, Long testPlanId) {
    var testCaseIds = tmsTestCaseExecutionRepository.findTestCaseIdsByLaunchId(launchId);
    if (testCaseIds.isEmpty()) {
      return;
    }
    var addedCount = tmsTestPlanService.addMissingTestCasesToTestPlan(projectId, testPlanId,
        testCaseIds);
    log.debug("Added {} test cases of launch: {} to test plan: {}", addedCount, launchId,
        testPlanId);
  }

  private static boolean hasRetentionPolicy(Collection<ItemAttributesRQ> attributes) {
    return attributes.stream().anyMatch(attribute ->
        RETENTION_POLICY_KEY.equalsIgnoreCase(attribute.getKey()));
  }

  /**
   * Validates that launch belongs to the specified project.
   *
   * @param launchId  launch ID
   * @param projectId project ID
   * @throws ReportPortalException if launch isn't found or doesn't belong to project
   */
  private void validateLaunchBelongsToProject(Long launchId, Long projectId) {
    if (!launchRepository.existsByIdAndProjectId(launchId, projectId)) {
      throw new ReportPortalException(
          ErrorType.LAUNCH_NOT_FOUND,
          launchId
      );
    }
  }
}
