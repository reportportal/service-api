package com.epam.reportportal.base.core.tms.service;

import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.NOT_FOUND;

import com.epam.reportportal.base.core.item.FinishTestItemHandler;
import com.epam.reportportal.base.core.item.UpdateTestItemHandler;
import com.epam.reportportal.base.core.tms.dto.NestedStepResult;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchExecutionStatisticRS;
import com.epam.reportportal.base.core.tms.dto.TmsManualScenarioRS;
import com.epam.reportportal.base.core.tms.dto.TmsStepRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionCommentRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionCommentRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationError;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationResultRS;
import com.epam.reportportal.base.core.tms.mapper.NestedStepItemBuilder;
import com.epam.reportportal.base.core.tms.mapper.TestCaseItemBuilder;
import com.epam.reportportal.base.core.tms.mapper.TmsManualScenarioMapper;
import com.epam.reportportal.base.core.tms.mapper.TmsTestCaseExecutionMapper;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseExecutionRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.filterable.TmsTestCaseExecutionFilterableRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.TestItemTypeEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsStepExecution;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseExecution;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.Page;
import com.epam.reportportal.base.model.item.UpdateTestItemRQ;
import com.epam.reportportal.base.reporting.FinishTestItemRQ;
import com.epam.reportportal.base.ws.converter.PagedResourcesAssembler;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.ListUtils;
import org.apache.commons.collections.CollectionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service implementation for managing TMS Test Case Executions. Handles both execution queries and creation for manual
 * launches.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TmsTestCaseExecutionServiceImpl implements TmsTestCaseExecutionService {

  /**
   * The statuses that make a test count as executed for the automatic milestone status.
   */
  private static final Set<StatusEnum> EXECUTED_STATUSES =
      EnumSet.of(StatusEnum.PASSED, StatusEnum.FAILED, StatusEnum.SKIPPED);

  private static final String TEST_CASE_EXECUTION_IN_LAUNCH =
      "Test Case execution: %d for Launch: %d";
  private static final int ADD_TO_LAUNCH_PARTITION_SIZE = 1000;

  private final TmsTestCaseExecutionRepository tmsTestCaseExecutionRepository;
  private final TmsTestCaseExecutionFilterableRepository tmsTestCaseExecutionFilterableRepository;
  private final TmsTestCaseVersionService tmsTestCaseVersionService;
  private final UpdateTestItemHandler updateTestItemHandler;
  private final FinishTestItemHandler finishTestItemHandler;
  private final TmsTestCaseExecutionCommentService tmsTestCaseExecutionCommentService;
  private final TmsTestCaseExecutionMapper tmsTestCaseExecutionMapper;
  private final TmsTestPlanService tmsTestPlanService;
  private final TestItemRepository testItemRepository;
  private final TestFolderItemService testFolderItemService;
  private final TestCaseItemService testCaseItemService;
  private final NestedStepsService nestedStepsService;
  private final TmsStepExecutionService tmsStepExecutionService;
  private final NestedStepItemBuilder nestedStepItemBuilder;
  private final TestCaseItemBuilder testCaseItemBuilder;
  private final TmsManualScenarioMapper tmsManualScenarioMapper;
  private final TmsMilestoneAutoStatusService tmsMilestoneAutoStatusService;
  private final TmsTestCaseExecutionBulkWriter bulkWriter;
  private final TmsExecutionTimeService executionTimeService;

  @PersistenceContext
  private EntityManager entityManager;

  private TmsTestCaseService tmsTestCaseService;
  private TmsManualLaunchService tmsManualLaunchService;

  @Autowired
  public void setTmsTestCaseService(
      TmsTestCaseService tmsTestCaseService) {
    this.tmsTestCaseService = tmsTestCaseService;
  }

  @Autowired
  public void setTmsManualLaunchService(
      TmsManualLaunchService tmsManualLaunchService) {
    this.tmsManualLaunchService = tmsManualLaunchService;
  }

  @Override
  @Transactional(readOnly = true)
  public Map<Long, TmsTestCaseExecution> getLastTestCasesExecutionsByTestCaseIds(
      List<Long> testCaseIds) {
    return Optional
        .ofNullable(tmsTestCaseExecutionRepository.findLastExecutionsByTestCaseIds(testCaseIds))
        .orElse(Collections.emptyList())
        .stream()
        .collect(Collectors.toMap(
            TmsTestCaseExecution::getTestCaseId, Function.identity()
        ));
  }

  @Override
  @Transactional(readOnly = true)
  public TmsTestCaseExecution getLastTestCaseExecution(Long testCaseId) {
    return tmsTestCaseExecutionRepository
        .findLastExecutionByTestCaseId(testCaseId)
        .orElse(null);
  }

  @Override
  @Transactional(readOnly = true)
  public Map<Long, TmsTestCaseExecution> findLastExecutionsByTestCaseIdsAndTestPlanId(
      List<Long> testCaseIds, Long testPlanId) {

    if (testCaseIds == null || testCaseIds.isEmpty()) {
      return Map.of();
    }

    return tmsTestCaseExecutionRepository
        .findLastExecutionsByTestCaseIdsAndTestPlanId(testCaseIds, testPlanId)
        .stream()
        .collect(Collectors.toMap(
            TmsTestCaseExecution::getTestCaseId,
            Function.identity(),
            (existing, replacement) -> existing // keep first in case of duplicates
        ));
  }

  @Override
  @Transactional(readOnly = true)
  public List<TmsTestCaseExecution> findByTestCaseIdAndTestPlanId(Long testCaseId,
      Long testPlanId) {

    if (testCaseId == null || testPlanId == null) {
      return List.of();
    }

    return tmsTestCaseExecutionRepository.findByTestCaseIdAndTestPlanId(testCaseId, testPlanId);
  }

  /**
   * Creates a complete test case execution with hierarchical structure. Orchestrates: 1. Find or create SUITE item
   * (test folder container) 2. Create TEST item (test case) under SUITE 3. Create nested steps from a manual scenario
   * (if exists) 4. Create TmsTestCaseExecution record 5. Create TmsStepExecution records for nested steps
   *
   * @param projectId project ID
   * @param testCase  test case entity
   * @param launch    launch entity
   */
  @Transactional
  @Override
  public void createExecution(long projectId, TmsTestCaseRS testCase,
      Launch launch) {
    createExecution(projectId, testCase, launch, null, null, null);
  }

  @Transactional
  @Override
  public void createExecution(long projectId,
      TmsTestCaseRS testCase,
      Launch launch,
      Map<Long, TestItem> suiteItemsByIds,
      Map<Long, String> testItemNamesByIds) {
    createExecution(projectId, testCase, launch, suiteItemsByIds, testItemNamesByIds, null);
  }

  @Transactional
  @Override
  public void createExecution(
      long projectId,
      TmsTestCaseRS testCase,
      Launch launch,
      Map<Long, TestItem> suiteItemsByIds,
      Map<Long, String> testItemNamesByIds,
      Set<Long> existingExecutionTestCaseIds) {
    log.debug("Creating execution for test case: {} in launch: {}",
        testCase.getId(), launch.getId());

    // Check if execution already exists - prevent duplicates
    if (existingExecutionTestCaseIds != null) {
      if (existingExecutionTestCaseIds.contains(testCase.getId())) {
        log.warn("Execution for test case: {} already exists in launch: {}, skipping",
            testCase.getId(), launch.getId());
        return;
      }
    } else if (tmsTestCaseExecutionRepository.existsByTestCaseIdAndLaunchId(
        testCase.getId(), launch.getId())) {
      log.warn("Execution for test case: {} already exists in launch: {}, skipping",
          testCase.getId(), launch.getId());
      return;
    }

    // Step 1: Find or create SUITE item for the test folder
    var testFolderId = testCase.getTestFolder().getId();

    var testFolderItem = testFolderItemService.findTestFolderItem(
        projectId, testFolderId, launch, suiteItemsByIds
    );
    testFolderItemService.markAsHavingChildren(testFolderItem);
    log.debug("SUITE item resolved: {}", testFolderItem.getItemId());

    // Step 2: Create TEST item (test case execution) under SUITE
    var testItem = testCaseItemService.createTestCaseItem(
        testCase,
        testFolderItem,
        launch,
        testItemNamesByIds
    );
    log.debug("TEST item created: {}", testItem.getItemId());

    // Step 3: Create nested steps from a manual scenario (if exists)
    var nestedSteps = List.<TestItem>of();
    var tmsStepIds = List.<Long>of();

    if (testCase.getManualScenario() != null && tmsManualScenarioMapper.isValidScenario(
        testCase.getManualScenario())) {
      var scenarioResult = createNestedStepsFromScenario(
          testCase.getManualScenario(), testItem, launch
      );
      nestedSteps = scenarioResult.getNestedSteps();
      tmsStepIds = scenarioResult.getTmsStepIds();

      if (!nestedSteps.isEmpty()) {
        log.trace("Nested steps created: {} for TEST item: {}", nestedSteps.size(),
            testItem.getItemId());
      }
    }

    // Step 4: Create TmsTestCaseExecution record
    var defaultVersionId = testCase.getDefaultVersionId() != null
        ? testCase.getDefaultVersionId()
        : tmsTestCaseVersionService
            .findDefaultVersionIdByTestCaseId(testCase.getId())
            .orElse(null);

    var execution = tmsTestCaseExecutionMapper.createTestCaseExecution(
        testCase, launch, testItem, defaultVersionId
    );
    execution = tmsTestCaseExecutionRepository.save(execution);
    log.trace("TmsTestCaseExecution created: {}", execution.getId());

    if (existingExecutionTestCaseIds != null) {
      existingExecutionTestCaseIds.add(testCase.getId());
    }

    // Step 5: Create TmsStepExecution records for nested steps
    if (!nestedSteps.isEmpty()) {
      tmsStepExecutionService.createTmsStepExecutions(
          execution.getId(), nestedSteps, launch, tmsStepIds
      );
      log.trace("Step execution records created: {}", nestedSteps.size());
    }

    log.debug("Successfully created execution for test case: {} in launch: {}",
        testCase.getId(), launch.getId());
  }

  /**
   * Creates nested steps from a manual scenario. Handles both steps-based and text-based scenarios.
   *
   * @param scenario       manual scenario
   * @param parentTestItem parent TEST item
   * @param launch         launch entity
   * @return result object containing nested steps and their TMS step IDs
   */
  @Transactional
  public NestedStepResult createNestedStepsFromScenario(
      TmsManualScenarioRS scenario,
      TestItem parentTestItem,
      Launch launch) {

    log.debug("Creating nested steps from scenario for test item: {}",
        parentTestItem.getItemId());

    if (tmsManualScenarioMapper.isStepsBasedScenario(scenario)) {
      var stepsScenario = tmsManualScenarioMapper.asStepsScenario(scenario);
      var nestedSteps = nestedStepsService.createNestedStepsFromStepScenario(
          stepsScenario, parentTestItem, launch
      );

      // Extract TMS step IDs for correlation
      var tmsStepIds = stepsScenario
          .getSteps()
          .stream()
          .map(TmsStepRS::getId)
          .toList();

      return new NestedStepResult(nestedSteps, tmsStepIds);

    } else if (tmsManualScenarioMapper.isTextBasedScenario(scenario)) {
      var textScenario = tmsManualScenarioMapper.asTextScenario(scenario);
      var nestedStep = nestedStepsService.createNestedStepFromTextScenario(
          textScenario, parentTestItem, launch
      );

      return new NestedStepResult(List.of(nestedStep), List.of());
    }

    log.warn("Unknown scenario type, no nested steps created");
    return new NestedStepResult(List.of(), List.of());
  }

  @Override
  @Transactional
  public BatchTestCaseOperationResultRS addTestCasesToLaunch(long projectId, Launch launch,
      List<Long> testCaseIds) {
    log.debug("Adding {} test cases to launch: {}", testCaseIds.size(), launch.getId());

    if (CollectionUtils.isEmpty(testCaseIds)) {
      log.debug("No test cases to add to launch: {}", launch.getId());
      return BatchTestCaseOperationResultRS.ofAdd(List.of(), List.of(), List.of());
    }

    var errors = new ArrayList<BatchTestCaseOperationError>();
    var successfulIds = new ArrayList<Long>();
    var skippedIds = new ArrayList<Long>();
    var seenTestCaseIds = new HashSet<Long>();

    // jOOQ shares this transaction but cannot see changes queued in Hibernate.
    entityManager.flush();
    entityManager.lock(launch, LockModeType.PESSIMISTIC_WRITE);
    var existingExecutionTestCaseIds = tmsTestCaseExecutionRepository.findTestCaseIdsByLaunchId(launch.getId());
    for (var partition : ListUtils.partition(testCaseIds, ADD_TO_LAUNCH_PARTITION_SIZE)) {
      var existingTestCaseIds = new HashSet<>(tmsTestCaseService.getExistingTestCaseIds(projectId, partition));

      // Find IDs that are valid and not already added to the launch
      var testCaseIdsInPartition = partition
          .stream()
          .filter(id -> {
            if (!seenTestCaseIds.add(id)) {
              log.warn("Duplicate test case {} in request for launch: {}, skipping", id,
                  launch.getId());
              errors.add(new BatchTestCaseOperationError(id, "Duplicate test case ID in request"));
              return false;
            }
            if (!existingTestCaseIds.contains(id)) {
              log.warn("Test case {} for project {} does not exist", id, projectId);
              errors.add(new BatchTestCaseOperationError(id, "Test case does not exist in the project"));
              return false;
            }
            if (existingExecutionTestCaseIds.contains(id)) {
              log.debug("Execution for test case: {} already exists in launch: {}, skipping", id,
                  launch.getId());
              skippedIds.add(id);
              return false;
            }
            return true;
          })
          .toList();

      if (testCaseIdsInPartition.isEmpty()) {
        continue;
      }

      // Reuse the snapshot mapper, but keep only one partition of source entities in memory.
      var testCasesMap = tmsTestCaseService.getByIdsMap(projectId, testCaseIdsInPartition, false);
      var cases = new ArrayList<TmsTestCaseRS>(testCaseIdsInPartition.size());
      for (var testCaseId : testCaseIdsInPartition) {
        var testCase = testCasesMap.get(testCaseId);
        if (testCase == null) {
          log.warn("Test case {} for project {} not found in batch fetch", testCaseId, projectId);
          errors.add(new BatchTestCaseOperationError(testCaseId, "Test case does not exist in the project"));
          continue;
        }

        cases.add(testCase);
        successfulIds.add(testCaseId);
      }
      if (!cases.isEmpty()) {
        bulkWriter.write(projectId, launch, cases);
      }
      if (testCaseIds.size() > ADD_TO_LAUNCH_PARTITION_SIZE) {
        entityManager.clear();
      }
    }

    var result = BatchTestCaseOperationResultRS.ofAdd(successfulIds, skippedIds, errors);

    log.debug("Batch add test cases to launch {} completed. Total: {}, Success: {}, "
            + "Skipped: {}, Failed: {}", launch.getId(), result.getTotalCount(),
        result.getSuccessCount(), result.getSkippedCount(), result.getFailureCount());

    return result;
  }

  @Override
  @Transactional
  public boolean addTestCaseToLaunch(long projectId, Launch launch, Long testCaseId) {
    log.debug("Adding {} test case to launch: {}", testCaseId, launch.getId());

    // Serialize the existence check with bulk additions to this same launch.
    entityManager.lock(launch, LockModeType.PESSIMISTIC_WRITE);
    if (tmsTestCaseExecutionRepository.existsByTestCaseIdAndLaunchId(testCaseId, launch.getId())) {
      log.debug("Test case: {} is already in launch: {}, skipped", testCaseId, launch.getId());
      return false;
    }

    // Checked once, here: passing the (empty, mutable) set stops createExecution from checking
    // again, so the returned outcome is the one this call wrote
    createExecution(projectId, tmsTestCaseService.getById(projectId, testCaseId, false), launch,
        null, null, new HashSet<>());

    log.debug("Added {} test case to launch: {}", testCaseId, launch.getId());
    return true;
  }

  @Transactional
  @Override
  public void deleteTestCaseExecutionFromLaunch(long projectId, Long launchId,
      Long executionId) {
    log.debug("Removing test case execution: {} from launch: {}", executionId, launchId);

    var execution = tmsTestCaseExecutionRepository.findById(executionId)
        .orElseThrow(
            () -> new ReportPortalException(
                "Test case execution not found: " + executionId)
        );

    if (execution.getExecutionComment() != null) {
      tmsTestCaseExecutionCommentService.deleteTestCaseExecutionComment(
          projectId, launchId, execution
      );
    }

    var testItem = execution.getTestItem();

    // Delete associated step executions
    tmsStepExecutionService.deleteStepExecutionsByTestCaseExecution(executionId);
    log.debug("Deleted step execution records for test case execution: {}", executionId);

    // Delete the execution record
    tmsTestCaseExecutionRepository.deleteById(executionId);
    log.debug("Deleted test case execution: {}", executionId);

    // The test item may already be gone (test_item_id is ON DELETE SET NULL)
    if (testItem == null) {
      log.debug("Test case execution: {} has no test item, nothing else to remove", executionId);
      return;
    }
    var suiteItemId = testItem.getParentId();
    var testItemId = testItem.getItemId();

    // Delete the TEST item and all its nested steps (cascade)
    testItemRepository.deleteById(testItemId);
    log.debug("Deleted TEST item: {} and its nested steps", testItemId);

    // Check if SUITE item has any remaining STEP children (test cases)
    if (suiteItemId != null) {
      var testChildrenCount = testItemRepository.countByParentIdAndType(
          suiteItemId, TestItemTypeEnum.STEP);

      if (testChildrenCount == 0) {
        log.debug("SUITE item: {} has no more STEP children, deleting it", suiteItemId);
        // Clean up folder-item link
        testFolderItemService.deleteTestFolderTestItemByTestItemId(suiteItemId);

        testItemRepository.deleteById(suiteItemId);
      } else {
        log.debug("SUITE item: {} still has {} STEP children", suiteItemId, testChildrenCount);
      }
    }

    log.debug("Successfully removed test case execution: {} from launch: {}", executionId,
        launchId);
  }

  @Override
  @Transactional(readOnly = true)
  public boolean isTestCaseInLaunch(Long testCaseId, Long launchId) {
    return tmsTestCaseExecutionRepository.existsByTestCaseIdAndLaunchId(testCaseId, launchId);
  }

  @Override
  @Transactional
  public void deleteByLaunchId(Long launchId) {
    log.debug("Deleting all executions for launch: {}", launchId);
    // Delete execution comments
    tmsTestCaseExecutionCommentService.deleteByLaunchId(launchId);
    // Delete executions
    tmsTestCaseExecutionRepository.deleteByLaunchId(launchId);
  }

  @Override
  @Transactional(readOnly = true)
  public Long countTestCasesInLaunch(Long launchId) {
    return tmsTestCaseExecutionRepository.countByLaunchId(launchId);
  }

  @Override
  @Transactional(readOnly = true)
  public boolean existsByTestItemId(Long testItemId) {
    return tmsTestCaseExecutionRepository.existsByTestItemId(testItemId);
  }

  @Override
  @Transactional(readOnly = true)
  public List<TmsTestCaseExecution> findByLaunchId(Long launchId) {
    log.debug("Finding executions by launch ID: {}", launchId);
    return tmsTestCaseExecutionRepository.findByLaunchId(launchId);
  }

  @Override
  @Transactional(readOnly = true)
  public List<TmsTestCaseExecution> findByLaunchIdWithDetails(Long launchId) {
    log.debug("Finding executions with details by launch ID: {}", launchId);
    return tmsTestCaseExecutionRepository.findByLaunchIdWithDetails(launchId);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<TmsTestCaseExecution> findByTestCaseExecutionIdAndLaunchId(
      Long testCaseExecutionId,
      Long launchId) {
    log.debug("Finding execution by test case ID: {} and launch ID: {}", testCaseExecutionId,
        launchId);
    return tmsTestCaseExecutionRepository.findByTestCaseExecutionIdAndLaunchId(testCaseExecutionId,
        launchId);
  }

  @Override
  @Transactional(readOnly = true)
  public Map<Long, TmsTestCaseExecution> findExecutionsByLaunchIdAsMap(Long launchId) {
    log.debug("Finding executions by launch ID as map: {}", launchId);

    return tmsTestCaseExecutionRepository.findByLaunchId(launchId)
        .stream()
        .collect(Collectors.toMap(
            TmsTestCaseExecution::getTestCaseId,
            Function.identity(),
            (existing, replacement) -> existing // keep first in case of duplicates
        ));
  }

  @Override
  public Page<TmsTestCaseExecutionRS> findByLaunchIdWithFilter(Long launchId, Filter filter,
      Pageable pageable) {
    log.debug("Finding test case executions for launch: {} with filter", launchId);

    // Get executions with filtering and pagination using filterable repository
    var executionsPage = tmsTestCaseExecutionFilterableRepository
        .findByLaunchIdWithFilter(launchId, filter, pageable);

    // Convert to RS using mapper
    return PagedResourcesAssembler
        .<TmsTestCaseExecutionRS>pageConverter()
        .apply(tmsTestCaseExecutionMapper.convertToPageTmsTestCaseExecutionRS(executionsPage,
            pageable));
  }

  @Override
  @Transactional(readOnly = true)
  public TmsTestCaseExecutionRS findByIdAndLaunchIdWithDetails(Long executionId, Long launchId) {
    log.debug("Finding test case execution: {} for launch: {}", executionId, launchId);

    // Find execution and verify it belongs to launch
    var execution = findByTestCaseExecutionIdAndLaunchId(executionId, launchId)
        .orElseThrow(() -> new ReportPortalException(
            ErrorType.NOT_FOUND,
            TEST_CASE_EXECUTION_IN_LAUNCH.formatted(executionId, launchId)
        ));

    return tmsTestCaseExecutionMapper.convert(execution);
  }

  @Override
  public Page<TmsTestCaseExecutionRS> findByTestCaseIdAndLaunchId(
      Long testCaseId,
      Long launchId,
      Pageable pageable) {
    log.debug("Finding executions for test case: {} in launch: {}", testCaseId, launchId);

    var executions =
        tmsTestCaseExecutionRepository.findByTestCaseIdAndLaunchId(testCaseId, launchId, pageable);

    return PagedResourcesAssembler
        .<TmsTestCaseExecutionRS>pageConverter()
        .apply(
            tmsTestCaseExecutionMapper.convertToPageTmsTestCaseExecutionRS(executions, pageable));
  }

  private void resetStepExecutionsForRetry(Long executionId, TestItem parentRetryItem,
      boolean startsAtRequestTime) {
    List<TmsStepExecution> stepExecutions = tmsStepExecutionService.getStepExecutionsByTestCaseExecution(executionId);
    for (TmsStepExecution stepExecution : stepExecutions) {
      var originalStep = stepExecution.getTestItem();
      if (originalStep != null) {
        var newStep = nestedStepItemBuilder.buildRetryNestedStepItem(originalStep, parentRetryItem);
        if (startsAtRequestTime) {
          // the steps of a re-run from the past start with it, not at the time of the request
          newStep.setStartTime(parentRetryItem.getStartTime());
        }

        newStep = testItemRepository.save(newStep);
        newStep.setPath(parentRetryItem.getPath() + "." + newStep.getItemId());
        newStep = testItemRepository.save(newStep);

        stepExecution.setTestItem(newStep);
        tmsStepExecutionService.updateTmsStepExecution(stepExecution);
      }
    }
  }

  @Override
  @Transactional
  public TmsTestCaseExecutionRS patch(
      MembershipDetails membershipDetails,
      ReportPortalUser user,
      Long executionId,
      Long launchId,
      TmsTestCaseExecutionRQ request) {
    log.debug("Updating test case execution: {} in launch: {}", executionId,
        launchId); //TODO check that anf think how to fix
    return findByTestCaseExecutionIdAndLaunchId(executionId, launchId)
        .map(execution -> {
          // Update execution fields from request
          var updated = false;
          // A result from the past: the times are checked before anything changes
          var launchOfTimes = executionTimeService.validate(request, execution.getTestItem(),
              execution.getLaunchId());
          var startTime = request.getStartTime();
          var endTime = request.getEndTime();

          if (request.getStatus() != null) {
            // Update test item status
            var testItem = execution.getTestItem();
            if (testItem != null && testItem.getItemResults() != null) {
              var targetStatus = StatusEnum.valueOf(request.getStatus().toUpperCase());
              var currentStatus = testItem.getItemResults().getStatus();

              if (currentStatus == targetStatus) {
                // Same status: only the times of the result change, when the request has them
                if (launchOfTimes.isPresent()) {
                  applyTimes(testItem, startTime, endTime);
                  testItem = testItemRepository.save(testItem);
                  execution.setTestItem(testItem);
                }
              } else if (targetStatus == StatusEnum.IN_PROGRESS || targetStatus == StatusEnum.TO_RUN) {
                if (currentStatus == StatusEnum.IN_PROGRESS || currentStatus == StatusEnum.TO_RUN) {
                  // Active <-> Active (e.g. TO_RUN -> IN_PROGRESS)
                  testItem.getItemResults().setStatus(targetStatus);
                  if (startTime != null) {
                    executionTimeService.applyStartTime(testItem, startTime);
                  }
                  testItem = testItemRepository.save(testItem);
                  execution.setTestItem(testItem);
                } else {
                  // Terminal -> Active (RETRY logic)
                  testItem.setHasRetries(true);
                  testItem = testItemRepository.save(testItem);
                  var oldPath = testItem.getPath();
                  var lastDot = oldPath != null ? oldPath.lastIndexOf('.') : -1;

                  testItem = testCaseItemBuilder.buildRetryTestCaseItem(testItem, targetStatus);
                  if (startTime != null) {
                    executionTimeService.applyStartTime(testItem, startTime);
                  }
                  execution.setTestItem(testItem);
                  testItem = testItemRepository.save(testItem);

                  // Build path
                  var newPath = lastDot >= 0 ? oldPath.substring(0, lastDot) + "." + testItem.getItemId()
                      : String.valueOf(testItem.getItemId());
                  testItem.setPath(newPath);
                  testItem = testItemRepository.save(testItem);

                  resetStepExecutionsForRetry(execution.getId(), testItem, startTime != null);
                }
              } else if (currentStatus == StatusEnum.IN_PROGRESS || currentStatus == StatusEnum.TO_RUN) {
                // Active -> Terminal
                if (startTime != null) {
                  // the finish computes the duration from the start of the item
                  executionTimeService.applyStartTime(testItem, startTime);
                  testItem = testItemRepository.save(testItem);
                }
                var finishRq = new FinishTestItemRQ();
                finishRq.setStatus(targetStatus.name());
                finishRq.setEndTime(endTime != null ? endTime
                    : executionTimeService.endOfUntimedFinish(testItem));

                finishTestItemHandler.finishTestItem(user, membershipDetails, testItem.getUuid(), finishRq);

                // Refresh test item after finish
                testItem = testItemRepository.findById(testItem.getItemId()).orElseThrow();
                execution.setTestItem(testItem);
              } else {
                // Terminal -> Terminal (Update logic)
                testItem = updateTestItemHandler.updateTestItem(
                    membershipDetails,
                    testItem,
                    UpdateTestItemRQ.builder().status(request.getStatus()).build(),
                    user
                );
                if (launchOfTimes.isPresent()) {
                  applyTimes(testItem, startTime, endTime);
                  testItem = testItemRepository.save(testItem);
                }
                execution.setTestItem(testItem);
              }
              var finalItem = execution.getTestItem();
              launchOfTimes.ifPresent(launch -> executionTimeService.extendLaunchEnd(launch,
                  finalItem.getItemResults() != null ? finalItem.getItemResults().getEndTime()
                      : null));
              // Add the test case to test plan for PASSED or FAILED status
              addTestCaseToTestPlan(membershipDetails.getProjectId(), execution,
                  request.getStatus());
              // An execution counts as executed with the status Passed, Failed or Skipped.
              if (EXECUTED_STATUSES.contains(targetStatus)) {
                tmsMilestoneAutoStatusService.onTestExecuted(execution.getLaunchId());
              }
              updated = true;
            }
          }

          if (request.getExecutionComment() != null) {
            tmsTestCaseExecutionCommentService.patchTestCaseExecutionComment(membershipDetails.getProjectId(),
                execution, request.getExecutionComment());
            updated = true;
          }

          if (updated) {
            execution = tmsTestCaseExecutionRepository.save(execution);
            log.debug("Test case execution: {} updated in launch: {}", executionId, launchId);
          }

          return tmsTestCaseExecutionMapper.convert(execution);
        })
        .orElseThrow(() -> new ReportPortalException(
            ErrorType.NOT_FOUND,
            TEST_CASE_EXECUTION_IN_LAUNCH.formatted(executionId, launchId)
        ));
  }

  /**
   * Sets the times of a request on a test item that keeps its status or stays final: the start,
   * and the end with its duration.
   */
  private void applyTimes(TestItem testItem, Instant startTime, Instant endTime) {
    if (startTime != null) {
      executionTimeService.applyStartTime(testItem, startTime);
    }
    var end = endTime != null ? endTime
        : testItem.getItemResults() != null ? testItem.getItemResults().getEndTime() : null;
    if (end != null) {
      // a new start changes the duration too, even when the end stays
      executionTimeService.applyEndTime(testItem, end);
    }
  }

  /**
   * Adds a test case to test plan if test item status is PASSED or FAILED.
   *
   * @param projectId the project ID of the launch
   * @param execution the test case execution
   * @param status    the new status
   */
  private void addTestCaseToTestPlan(Long projectId, TmsTestCaseExecution execution,
      String status) {
    if (status == null) {
      return;
    }
    var statusEnum = StatusEnum.valueOf(status.toUpperCase());

    // Check if the status is PASSED or FAILED
    if (statusEnum == StatusEnum.PASSED || statusEnum == StatusEnum.FAILED) {
      tmsManualLaunchService
          .getTestPlanIdByLaunchId(execution.getLaunchId())
          .ifPresentOrElse(
              testPlanId -> {
                var testCaseId = execution.getTestCaseId();

                var added = tmsTestPlanService.addTestCaseToTestPlan(projectId, testPlanId,
                    testCaseId);

                if (added) {
                  log.debug("Added test case: {} to test plan: {} due to {} status",
                      testCaseId, testPlanId, status);
                } else {
                  log.debug("Test case: {} already exists in test plan: {} or failed to add",
                      testCaseId, testPlanId);
                }
              },
              () -> log.warn("No test plan ID found for launch: {}, skipping test case addition",
                  execution.getLaunchId())
          );
    }
  }

  @Override
  @Transactional(readOnly = true)
  public boolean existsByTestCaseExecutionIdAndLaunchId(Long executionId, Long launchId) {
    return tmsTestCaseExecutionRepository.existsByTestCaseExecutionIdAndLaunchId(executionId,
        launchId);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Long> findExecutionIdsInLaunch(List<Long> executionIds, Long launchId) {
    if (executionIds.isEmpty()) {
      return List.of();
    }
    return tmsTestCaseExecutionRepository.findIdsByIdInAndLaunchId(executionIds, launchId);
  }

  @Override
  @Transactional
  public TmsTestCaseExecutionCommentRS putTestCaseExecutionComment(Long projectId, Long launchId,
      Long executionId, TmsTestCaseExecutionCommentRQ request) {
    var execution = findByTestCaseExecutionIdAndLaunchId(executionId, launchId)
        .orElseThrow(() -> new ReportPortalException(
            ErrorType.NOT_FOUND,
            TEST_CASE_EXECUTION_IN_LAUNCH.formatted(executionId, launchId)
        ));

    return tmsTestCaseExecutionCommentService.putTestCaseExecutionComment(projectId, execution,
        request);
  }

  @Override
  @Transactional
  public TmsTestCaseExecutionCommentRS patchTestCaseExecutionComment(Long projectId, Long launchId,
      Long executionId, TmsTestCaseExecutionCommentRQ request) {
    var execution = findByTestCaseExecutionIdAndLaunchId(executionId, launchId)
        .orElseThrow(() -> new ReportPortalException(
            ErrorType.NOT_FOUND,
            TEST_CASE_EXECUTION_IN_LAUNCH.formatted(executionId, launchId)
        ));

    return tmsTestCaseExecutionCommentService.patchTestCaseExecutionComment(projectId, execution,
        request);
  }

  @Override
  @Transactional
  public void deleteTestCaseExecutionComment(Long projectId, Long launchId, Long executionId) {
    if (!existsByTestCaseExecutionIdAndLaunchId(executionId,
        launchId)) {
      throw new ReportPortalException(
          NOT_FOUND,
          TEST_CASE_EXECUTION_IN_LAUNCH.formatted(executionId, launchId)
      );
    }
    tmsTestCaseExecutionCommentService.deleteTestCaseExecutionComment(
        projectId, launchId, executionId
    );
  }

  /**
   * Builds execution statistics for a manual launch. Total is counted independently to include any possible statuses.
   */
  @Transactional(readOnly = true)
  @Override
  public TmsManualLaunchExecutionStatisticRS getTestCaseExecutionStatistic(Long launchId) {
    // Aggregate per-status counts
    var testCaseExecutionCountsByLaunchId =
        tmsTestCaseExecutionRepository.findTestCaseExecutionCountsByLaunchId(launchId);

    long total = tmsTestCaseExecutionRepository.countByLaunchId(launchId);

    var failed = 0;
    var passed = 0;
    var toRun = 0;
    var inProgress = 0;
    var skipped = 0;

    if (CollectionUtils.isNotEmpty(testCaseExecutionCountsByLaunchId)) {
      for (var row : testCaseExecutionCountsByLaunchId) {
        var status = row.getStatus() != null ? row.getStatus().toUpperCase() : "";
        var count = row.getCount() != null ? row.getCount() : 0L;

        switch (status) {
          case "FAILED" -> failed += (int) count;
          case "PASSED" -> passed += (int) count;
          case "TO_RUN" -> toRun += (int) count;
          case "IN_PROGRESS" -> inProgress += (int) count;
          case "SKIPPED" -> skipped += (int) count;
          default -> { /* ignore unknown statuses in the breakdown */ }
        }
      }
    }

    return TmsManualLaunchExecutionStatisticRS.builder()
        .total((int) total)
        .failed(failed)
        .passed(passed)
        .toRun(toRun)
        .inProgress(inProgress)
        .skipped(skipped)
        .build();
  }

  @Override
  @Transactional(readOnly = true)
  public Map<Long, TmsManualLaunchExecutionStatisticRS> getTestCaseExecutionStatistic(
      List<Long> launchIds) {
    if (launchIds == null || launchIds.isEmpty()) {
      return Collections.emptyMap();
    }

    var testCaseExecutionCountsByLaunchIds = tmsTestCaseExecutionRepository.findTestCaseExecutionCountsByLaunchIds(
        launchIds
    );

    // Temporary accumulator per launchId
    final Map<Long, TmsManualLaunchExecutionStatisticRS> result = new HashMap<>();

    for (var tmsTestCaseExecutionStatusCountByLaunch : testCaseExecutionCountsByLaunchIds) {
      if (tmsTestCaseExecutionStatusCountByLaunch == null
          || tmsTestCaseExecutionStatusCountByLaunch.getLaunchId() == null) {
        continue;
      }
      var launchId = tmsTestCaseExecutionStatusCountByLaunch.getLaunchId();
      var count = Math.toIntExact(tmsTestCaseExecutionStatusCountByLaunch.getCount() != null ?
          tmsTestCaseExecutionStatusCountByLaunch.getCount() : 0);
      var status = tmsTestCaseExecutionStatusCountByLaunch.getStatus() != null ?
          tmsTestCaseExecutionStatusCountByLaunch.getStatus().toUpperCase() : "";

      var statisticRS = result.computeIfAbsent(launchId,
          k -> new TmsManualLaunchExecutionStatisticRS());
      // Increase total for any status
      statisticRS.setTotal(statisticRS.getTotal() + count);

      // Route known statuses
      switch (status) {
        case "FAILED" -> statisticRS.setFailed(statisticRS.getFailed() + count);
        case "PASSED" -> statisticRS.setPassed(statisticRS.getPassed() + count);
        case "TO_RUN" -> statisticRS.setToRun(statisticRS.getToRun() + count);
        case "IN_PROGRESS" -> statisticRS.setInProgress(statisticRS.getInProgress() + count);
        case "SKIPPED" -> statisticRS.setSkipped(statisticRS.getSkipped() + count);
        default -> {
          // Unknown statuses are counted only in total
        }
      }
    }
    return result;
  }
}
