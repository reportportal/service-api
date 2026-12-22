package com.epam.reportportal.base.core.tms.service;

import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.BAD_REQUEST_ERROR;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.NOT_FOUND;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.RESOURCE_ALREADY_EXISTS;

import com.epam.reportportal.base.core.tms.TmsTestCasePriority;
import com.epam.reportportal.base.core.tms.dto.CreateTmsTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.CreateTmsTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.DuplicateTmsTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.DuplicateTmsTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseInTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchAddTestCasesToPlanRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchRemoveTestCasesFromPlanRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationError;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationResultRS;
import com.epam.reportportal.base.core.tms.mapper.TmsTestPlanMapper;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsMilestoneRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestPlanRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestPlanTestCaseRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.filterable.TmsTestPlanFilterableRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestPlan;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.Page;
import com.epam.reportportal.base.ws.converter.PagedResourcesAssembler;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.ListUtils;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

@Service
@RequiredArgsConstructor
@Slf4j
public class TmsTestPlanServiceImpl implements TmsTestPlanService {

  private static final String TMS_TEST_PLAN_NOT_FOUND_BY_ID =
      "TMS Test Plan with id: %d for project: %d";
  private static final String TMS_TEST_PLAN_NOT_IN_PROJECT =
      "Test plan '%s' is not under the specified project.";
  private static final String TMS_MILESTONE_NOT_FOUND_BY_ID =
      "TMS Milestone with id: %d for project: %d";
  private static final String TMS_TEST_PLAN_IN_MILESTONE = "Test plan %d in milestone %d";
  private static final String TARGET_MILESTONE_IS_SOURCE =
      "The target milestone must differ from the milestone the test plan is in";
  private static final String TMS_TEST_PLAN_NAME_IN_MILESTONE =
      "Test plan with name '%s' in milestone %d";
  private static final int INSERT_CHUNK_SIZE = 1000;
  private static final String NO_TEST_CASES_TO_ADD =
      "The folders contain no test cases, so the test plan would be created empty";
  private static final String SELECTION_OF_TEST_PLAN =
      "A new test plan takes a selection of the Test Case Library list, not of a test plan";
  private static final String NOT_ALL_TEST_CASES_ADDED =
      "Only %d of %d test cases could be added to the new test plan, so it was not created";

  private final LaunchRepository launchRepository;
  private final TmsTestPlanRepository testPlanRepository;
  private final TmsMilestoneRepository tmsMilestoneRepository;
  private final TmsTestPlanFilterableRepository tmsTestPlanFilterableRepository;
  private final TmsTestPlanMapper tmsTestPlanMapper;
  private final TmsTestPlanAttributeService tmsTestPlanAttributeService;
  private final TmsTestPlanTestCaseRepository tmsTestPlanTestCaseRepository;
  private final TmsTestCaseService tmsTestCaseService;
  private final TmsTestPlanExecutionService tmsTestPlanExecutionService;
  private final TmsTestFolderService tmsTestFolderService;
  private final TmsFolderTestCaseResolver tmsFolderTestCaseResolver;
  private final TmsTestCaseSelectionResolver tmsTestCaseSelectionResolver;

  @Override
  @Transactional(readOnly = true)
  public TmsTestPlanRS getById(long projectId, Long testPlanId) {
    return testPlanRepository.findByIdAndProjectId(testPlanId, projectId)
        .map(tmsTestPlanExecutionService::enrichWithStatistics)
        .map(tmsTestPlanMapper::convertTmsTestPlanWithStatisticToRS)
        .orElseThrow(() -> new ReportPortalException(
            NOT_FOUND, TMS_TEST_PLAN_NOT_FOUND_BY_ID.formatted(testPlanId, projectId))
        );
  }

  @Override
  @Transactional
  public TmsTestPlanRS create(long projectId, TmsTestPlanRQ testPlanRQ) {
    verifyMilestoneExistsIfPresent(projectId, testPlanRQ);
    var tmsTestPlan = saveTestPlan(projectId, testPlanRQ);

    return tmsTestPlanMapper.convertTmsTestPlanWithStatisticToRS(
        tmsTestPlanExecutionService.enrichWithStatistics(tmsTestPlan)
    );
  }

  @Override
  @Transactional
  public CreateTmsTestPlanRS createWithTestCases(long projectId, CreateTmsTestPlanRQ request) {
    // Everything is checked before the plan is saved, so a failed request creates nothing
    verifyMilestoneExistsIfPresent(projectId, request);
    var testCaseIds = request.getTestCaseIds() != null
        ? List.copyOf(new LinkedHashSet<>(request.getTestCaseIds()))
        : List.<Long>of();
    if (!testCaseIds.isEmpty()) {
      tmsTestCaseService.validateTestCasesExist(projectId, testCaseIds);
    }
    // The new plan takes the Test Case Library list; a selection of a plan's list is rejected
    if (request.getSelection() != null && request.getSelection().getTestPlanId() != null) {
      throw new ReportPortalException(BAD_REQUEST_ERROR, SELECTION_OF_TEST_PLAN);
    }
    // A "select all" selection is added like folders, as when adding to an existing plan
    var folderTestCaseIds = request.getSelection() != null
        ? tmsTestCaseSelectionResolver.resolveForTestPlan(projectId, request.getSelection())
        : tmsFolderTestCaseResolver.resolveForTestPlan(projectId, request.getFolderIds());
    var testCaseIdsToAdd = new LinkedHashSet<>(testCaseIds);
    testCaseIdsToAdd.addAll(folderTestCaseIds);
    if (request.hasTestCases() && testCaseIdsToAdd.isEmpty()) {
      throw new ReportPortalException(BAD_REQUEST_ERROR, NO_TEST_CASES_TO_ADD);
    }

    var tmsTestPlan = saveTestPlan(projectId, request);

    BatchTestCaseOperationResultRS addTestCasesStatistic = null;
    if (request.hasTestCases()) {
      addTestCasesStatistic = addTestCasesToPlan(projectId, tmsTestPlan.getId(), testCaseIds,
          folderTestCaseIds);
      // A test case deleted after the check is not inserted: roll back instead of a partial plan
      if (addTestCasesStatistic.getSuccessCount() != testCaseIdsToAdd.size()) {
        throw new ReportPortalException(BAD_REQUEST_ERROR, NOT_ALL_TEST_CASES_ADDED.formatted(
            addTestCasesStatistic.getSuccessCount(), testCaseIdsToAdd.size()));
      }
    }

    var response = tmsTestPlanMapper.convertToCreateTmsTestPlanRS(
        tmsTestPlanExecutionService.enrichWithStatistics(tmsTestPlan));
    response.setAddTestCasesStatistic(addTestCasesStatistic);
    return response;
  }

  private TmsTestPlan saveTestPlan(long projectId, TmsTestPlanRQ request) {
    var tmsTestPlan = tmsTestPlanMapper.convertFromRQ(projectId, request);

    testPlanRepository.save(tmsTestPlan);

    tmsTestPlanAttributeService.createTestPlanAttributes(projectId, tmsTestPlan,
        request.getAttributes());
    return tmsTestPlan;
  }

  @Override
  @Transactional
  public TmsTestPlanRS update(long projectId, Long testPlanId, TmsTestPlanRQ testPlanRQ) {
    verifyMilestoneExistsIfPresent(projectId, testPlanRQ);
    return testPlanRepository.findByIdAndProjectId(testPlanId, projectId)
        .map((var existingTestPlan) -> {
          tmsTestPlanMapper.update(existingTestPlan,
              tmsTestPlanMapper.convertFromRQ(projectId, testPlanRQ));

          tmsTestPlanAttributeService.updateTestPlanAttributes(projectId, existingTestPlan,
              testPlanRQ.getAttributes());

          return tmsTestPlanMapper.convertTmsTestPlanWithStatisticToRS(
              tmsTestPlanExecutionService.enrichWithStatistics(existingTestPlan)
          );
        })
        .orElseGet(() -> create(projectId, testPlanRQ));
  }

  @Override
  @Transactional
  public TmsTestPlanRS patch(long projectId, Long testPlanId, TmsTestPlanRQ testPlanRQ) {
    verifyMilestoneExistsIfPresent(projectId, testPlanRQ);
    return testPlanRepository.findByIdAndProjectId(testPlanId, projectId)
        .map((var existingTestPlan) -> {
          tmsTestPlanMapper.patch(existingTestPlan,
              tmsTestPlanMapper.convertFromRQ(projectId, testPlanRQ));

          tmsTestPlanAttributeService.updateTestPlanAttributes(projectId, existingTestPlan,
              testPlanRQ.getAttributes());

          return tmsTestPlanMapper.convertTmsTestPlanWithStatisticToRS(
              tmsTestPlanExecutionService.enrichWithStatistics(existingTestPlan)
          );
        }).orElseThrow(() -> new ReportPortalException(
            NOT_FOUND, TMS_TEST_PLAN_NOT_FOUND_BY_ID.formatted(testPlanId, projectId))
        );
  }

  @Override
  @Transactional
  public void delete(long projectId, Long testPlanId) {
    if (!Boolean.TRUE.equals(testPlanRepository.existsByIdAndProject_Id(testPlanId, projectId))) {
      throw new ReportPortalException(NOT_FOUND, TMS_TEST_PLAN_NOT_FOUND_BY_ID.formatted(testPlanId, projectId));
    }
    launchRepository.clearTestPlanIdsByProjectIdAndTestPlanIds(projectId, List.of(testPlanId));
    tmsTestPlanAttributeService.deleteAllByTestPlanId(testPlanId);
    testPlanRepository.deleteByIdAndProjectId(testPlanId, projectId);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<TmsTestPlanRS> getByCriteria(Long projectId, Filter filter, Pageable pageable) {
    var testPlanIds = tmsTestPlanFilterableRepository.findIdsByProjectIdAndFilter(
        projectId, filter, pageable
    );

    if (testPlanIds.isEmpty()) {
      return PagedResourcesAssembler
          .<TmsTestPlanRS>pageConverter()
          .apply(new PageImpl<>(Collections.emptyList(), pageable, 0));
    }

    var testPlans = testPlanRepository
        .findByIdsWithAttributes(testPlanIds.getContent()).stream()
        .collect(Collectors.toMap(TmsTestPlan::getId, Function.identity()));

    var orderedTestPlans = tmsTestPlanExecutionService.enrichWithStatistics(
        testPlanIds
            .getContent()
            .stream()
            .map(testPlans::get)
            .toList()
    );

    return PagedResourcesAssembler
        .<TmsTestPlanRS>pageConverter()
        .apply(tmsTestPlanMapper
            .convertTmsTestPlanWithStatisticToRS(orderedTestPlans, pageable,
                testPlanIds.getTotalElements()));
  }

  private BatchTestCaseOperationResultRS addTestCasesToPlan(Long projectId, Long testPlanId,
      List<Long> testCaseIds) {
    verifyTestPlanExists(projectId, testPlanId);
    return addTestCasesToPlan(projectId, testPlanId, testCaseIds, List.of());
  }

  @Override
  @Transactional
  public BatchTestCaseOperationResultRS addTestCasesToPlan(Long projectId, Long testPlanId,
      BatchAddTestCasesToPlanRQ request) {
    verifyTestPlanExists(projectId, testPlanId);
    // A "select all" selection is added like folders: test cases already in the plan are skipped
    var folderTestCaseIds = request.getSelection() != null
        ? tmsTestCaseSelectionResolver.resolveForTestPlan(projectId, request.getSelection())
        : tmsFolderTestCaseResolver.resolveForTestPlan(projectId, request.getFolderIds());
    return addTestCasesToPlan(projectId, testPlanId,
        request.getTestCaseIds() != null ? request.getTestCaseIds() : List.of(), folderTestCaseIds);
  }

  /**
   * Adds the explicit and the folder-resolved test cases. A test case already in the plan is
   * skipped, whether it was given by ID or reached through a folder; an unknown or repeated
   * explicit ID is an error.
   */
  private BatchTestCaseOperationResultRS addTestCasesToPlan(Long projectId, Long testPlanId,
      List<Long> testCaseIds, List<Long> folderTestCaseIds) {
    var errors = new ArrayList<BatchTestCaseOperationError>();
    var skippedTestCaseIds = new ArrayList<Long>();

    // Get existing test case IDs for the project
    var existingTestCaseIds = new HashSet<>(
        tmsTestCaseService.getExistingTestCaseIds(projectId, testCaseIds)
    );

    // Get test case IDs already added to the plan
    var testCaseIdsAreInTestPlan = new HashSet<>(
        tmsTestPlanTestCaseRepository.findTestCaseIdsByTestPlanId(testPlanId)
    );

    var requestedTestCaseIds = new HashSet<Long>();
    var testCaseIdsToAdd = new LinkedHashSet<Long>();
    for (var testCaseId : testCaseIds) {
      if (!requestedTestCaseIds.add(testCaseId)) {
        errors.add(new BatchTestCaseOperationError(testCaseId,
            String.format("Test case with id %s is repeated in the request", testCaseId)));
      } else if (!existingTestCaseIds.contains(testCaseId)) {
        errors.add(new BatchTestCaseOperationError(testCaseId,
            String.format("Test case with id %s not found", testCaseId)));
      } else if (testCaseIdsAreInTestPlan.contains(testCaseId)) {
        skippedTestCaseIds.add(testCaseId);
      } else {
        testCaseIdsToAdd.add(testCaseId);
      }
    }

    for (var testCaseId : folderTestCaseIds) {
      if (!requestedTestCaseIds.add(testCaseId)) {
        continue;
      }
      if (testCaseIdsAreInTestPlan.contains(testCaseId)) {
        skippedTestCaseIds.add(testCaseId);
      } else {
        testCaseIdsToAdd.add(testCaseId);
      }
    }

    // Count only the rows the statement really inserted: a concurrent request may have won
    var addedTestCaseIds = new HashSet<Long>();
    for (var chunk : ListUtils.partition(List.copyOf(testCaseIdsToAdd), INSERT_CHUNK_SIZE)) {
      addedTestCaseIds.addAll(
          tmsTestPlanTestCaseRepository.insertTestPlanTestCasesInProject(projectId, testPlanId,
              chunk));
    }

    var successTestCaseIds = new ArrayList<Long>();
    for (var testCaseId : testCaseIdsToAdd) {
      if (addedTestCaseIds.contains(testCaseId)) {
        successTestCaseIds.add(testCaseId);
      } else {
        // Not inserted: a concurrent request has just added it to the plan
        skippedTestCaseIds.add(testCaseId);
      }
    }
    return BatchTestCaseOperationResultRS.ofAdd(successTestCaseIds, skippedTestCaseIds, errors);
  }

  @Override
  @Transactional
  public BatchTestCaseOperationResultRS removeTestCasesFromPlan(Long projectId, Long testPlanId,
      BatchRemoveTestCasesFromPlanRQ request) {
    verifyTestPlanExists(projectId, testPlanId);
    return removeTestCasesFromPlan(projectId, testPlanId,
        tmsTestCaseSelectionResolver.resolveForTestPlanRemoval(projectId, testPlanId, request));
  }

  @Override
  @Transactional
  public BatchTestCaseOperationResultRS removeTestCasesFromPlan(Long projectId, Long testPlanId,
      List<Long> testCaseIds) {

    verifyTestPlanExists(projectId, testPlanId);

    var errors = new ArrayList<BatchTestCaseOperationError>();
    var totalCount = testCaseIds.size();

    // Get test case IDs that are actually in the plan
    var testCaseIdsInTestPlan = new HashSet<>(
        tmsTestPlanTestCaseRepository.findTestCaseIdsByTestPlanId(testPlanId)
    );

    var testCaseIdsToRemove = new LinkedHashSet<Long>();
    for (var testCaseId : testCaseIds) {
      // Check if a test case is in the plan (a repeated id is not in the plan any more)
      if (!testCaseIdsInTestPlan.contains(testCaseId) || !testCaseIdsToRemove.add(testCaseId)) {
        errors.add(new BatchTestCaseOperationError(testCaseId,
            String.format("Test case with id %s not found in test plan", testCaseId)));
      }
    }

    var removedTestCaseIds = new HashSet<Long>();
    if (!testCaseIdsToRemove.isEmpty()) {
      // Count only the rows the statement really deleted: a concurrent request may have won
      removedTestCaseIds.addAll(tmsTestPlanTestCaseRepository.deleteByTestPlanIdAndTestCaseIds(
          testPlanId, List.copyOf(testCaseIdsToRemove)));
      for (var testCaseId : testCaseIdsToRemove) {
        if (!removedTestCaseIds.contains(testCaseId)) {
          errors.add(new BatchTestCaseOperationError(testCaseId,
              String.format("Test case with id %s not found in test plan", testCaseId)));
        }
      }
    }

    return tmsTestPlanMapper.convertToRS(totalCount, removedTestCaseIds.size(), errors);
  }

  @Override
  @Transactional
  public boolean addTestCaseToTestPlan(Long projectId, Long testPlanId, Long testCaseId) {
    return tmsTestPlanTestCaseRepository.insertTestPlanTestCaseInProject(projectId, testPlanId,
        testCaseId) == 1;
  }

  @Override
  @Transactional
  public int addMissingTestCasesToTestPlan(Long projectId, Long testPlanId,
      Collection<Long> testCaseIds) {
    var addedCount = 0;
    for (var chunk : ListUtils.partition(List.copyOf(testCaseIds), INSERT_CHUNK_SIZE)) {
      addedCount += tmsTestPlanTestCaseRepository.insertTestPlanTestCasesInProject(projectId,
          testPlanId, chunk).size();
    }
    return addedCount;
  }

  @Override
  @Transactional
  public DuplicateTmsTestPlanRS duplicate(MembershipDetails membershipDetails,
      ReportPortalUser user, Long testPlanId,
      DuplicateTmsTestPlanRQ duplicateTestPlanRQ) {
    var projectId = membershipDetails.getProjectId();
    // Get original test plan
    var originalTestPlan = testPlanRepository
        .findByIdAndProjectId(testPlanId, projectId)
        .orElseThrow(() -> new ReportPortalException(
            NOT_FOUND, TMS_TEST_PLAN_NOT_FOUND_BY_ID.formatted(testPlanId, projectId))
        );
    verifyMilestoneExistsIfPresent(projectId, duplicateTestPlanRQ);

    // Duplicate test plan entity
    var duplicatedTestPlan = tmsTestPlanMapper.duplicateTestPlan(originalTestPlan,
        duplicateTestPlanRQ);

    duplicatedTestPlan = testPlanRepository.save(duplicatedTestPlan);

    // Duplicate test plan attributes
    tmsTestPlanAttributeService.createTestPlanAttributes(
        projectId, duplicatedTestPlan, duplicateTestPlanRQ.getAttributes()
    );

    // A test plan references the test cases of the library: the copy links the same test cases
    var testCaseIds = findTestCaseIdsToCopy(originalTestPlan.getId(),
        duplicateTestPlanRQ.getPriorities());
    var linkedTestCasesStatistic = testCaseIds.isEmpty()
        ? tmsTestPlanMapper.convertToRS(0, 0, List.of())
        : addTestCasesToPlan(projectId, duplicatedTestPlan.getId(), testCaseIds);

    return tmsTestPlanMapper.buildDuplicateTestPlanResponse(duplicatedTestPlan,
        linkedTestCasesStatistic);
  }

  /**
   * Finds the test cases of the plan to link to its copy.
   *
   * @param testPlanId the source test plan ID
   * @param priorities null for all test cases; otherwise only those of these priorities, so an empty
   *                   list gives none
   * @return test case IDs
   */
  private List<Long> findTestCaseIdsToCopy(Long testPlanId, List<TmsTestCasePriority> priorities) {
    if (priorities == null) {
      return tmsTestPlanTestCaseRepository.findTestCaseIdsByTestPlanId(testPlanId);
    }
    var priorityNames = priorities.stream()
        .filter(Objects::nonNull)
        .map(TmsTestCasePriority::name)
        .collect(Collectors.toSet());
    if (priorityNames.isEmpty()) {
      return List.of();
    }
    return tmsTestPlanTestCaseRepository.findTestCaseIdsByTestPlanIdAndPriorities(testPlanId,
        priorityNames);
  }

  @Override
  @Transactional(readOnly = true)
  public Map<TmsTestCasePriority, Long> countTestCasesByPriority(long projectId,
      Long testPlanId) {
    verifyTestPlanExists(projectId, testPlanId);
    var counts = new EnumMap<TmsTestCasePriority, Long>(TmsTestCasePriority.class);
    for (var priority : TmsTestCasePriority.values()) {
      counts.put(priority, 0L);
    }
    var priorityNames = Arrays.stream(TmsTestCasePriority.values())
        .map(TmsTestCasePriority::name)
        .collect(Collectors.toSet());
    // a value outside the known priorities cannot be chosen in the filter, so it is not counted
    tmsTestPlanTestCaseRepository.countTestCasesByPriority(testPlanId).stream()
        .filter(row -> priorityNames.contains(row.getPriority()))
        .forEach(row -> counts.put(TmsTestCasePriority.valueOf(row.getPriority()),
            row.getCount()));
    return counts;
  }

  @Override
  @Transactional
  public DuplicateTmsTestPlanRS duplicate(MembershipDetails membershipDetails,
      ReportPortalUser user, Long testPlanId, Long targetMilestoneId) {
    var projectId = membershipDetails.getProjectId();
    // Get original test plan
    var originalTestPlan = testPlanRepository
        .findByIdAndProjectId(testPlanId, projectId)
        .orElseThrow(() -> new ReportPortalException(
            NOT_FOUND, TMS_TEST_PLAN_NOT_FOUND_BY_ID.formatted(testPlanId, projectId))
        );

    // Duplicate test plan entity
    var duplicatedTestPlan = tmsTestPlanMapper.duplicateTestPlan(originalTestPlan,
        targetMilestoneId);

    duplicatedTestPlan = testPlanRepository.save(duplicatedTestPlan);

    // Duplicate test plan attributes
    tmsTestPlanAttributeService.duplicateTestPlanAttributes(originalTestPlan, duplicatedTestPlan);

    // Get test case IDs from the original plan
    var originalTestCaseIds = tmsTestPlanTestCaseRepository.findTestCaseIdsByTestPlanId(
        originalTestPlan.getId());

    // Process test case duplication and addition to plan
    var duplicateTestCasesStatistic = processBatchTestCaseDuplication(membershipDetails,
        user,
        duplicatedTestPlan.getId(),
        originalTestCaseIds);

    return tmsTestPlanMapper.buildDuplicateTestPlanResponse(duplicatedTestPlan,
        duplicateTestCasesStatistic);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<TmsTestCaseInTestPlanRS> getTestCasesAddedToPlan(Long projectId, Long testPlanId,
      Filter filter, Pageable pageable) {
    verifyTestPlanExists(projectId, testPlanId);
    return tmsTestCaseService.getTestCasesInTestPlan(projectId, testPlanId, filter, pageable);
  }

  @Override
  @Transactional(readOnly = true)
  public TmsTestCaseInTestPlanRS getTestCaseInTestPlan(Long projectId, Long testPlanId,
      Long testCaseId) {
    verifyTestPlanExists(projectId, testPlanId);
    return tmsTestCaseService.getTestCaseInTestPlan(projectId, testPlanId, testCaseId);
  }

  @Override
  public void verifyTestPlanExists(Long projectId, Long testPlanId) {
    if (!testPlanRepository.existsByIdAndProject_Id(testPlanId, projectId)) {
      throw new ReportPortalException(
          NOT_FOUND, TMS_TEST_PLAN_NOT_FOUND_BY_ID.formatted(testPlanId, projectId)
      );
    }
  }

  @Override
  @Transactional(readOnly = true)
  public Page<TmsTestFolderRS> getTestFoldersFromPlan(Long projectId, Long testPlanId,
      Pageable pageable) {
    verifyTestPlanExists(projectId, testPlanId);

    return tmsTestFolderService.getFoldersByTestPlanId(projectId, testPlanId, pageable);
  }

  @Override
  @Transactional(readOnly = true)
  public Map<Long, TmsTestPlan> getTestPlanMap(Long projectId, List<Long> testPlanIds) {
    if (CollectionUtils.isEmpty(testPlanIds)) {
      return Collections.emptyMap();
    }

    return testPlanRepository
        .findByProjectIdAndIds(projectId, testPlanIds)
        .stream()
        .collect(Collectors.toMap(TmsTestPlan::getId, Function.identity()));
  }

  @Override
  @Transactional(readOnly = true)
  public TmsTestPlan getEntityById(Long projectId, Long testPlanId) {
    return testPlanRepository
        .findByIdAndProjectId(testPlanId, projectId)
        .orElse(null);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Long> getTestCaseIdsAddedToPlan(long projectId, Long testPlanId) {
    verifyTestPlanExists(projectId, testPlanId);
    return tmsTestCaseService.getTestCaseIdsInTestPlan(projectId, testPlanId);
  }

  @Override
  @Transactional
  public void moveTestPlanToMilestone(Long projectId, Long milestoneId, Long testPlanId,
      Long targetMilestoneId) {
    verifyMilestoneExists(projectId, milestoneId);
    var testPlan = testPlanRepository.findByIdAndProjectId(testPlanId, projectId)
        .orElseThrow(() -> new ReportPortalException(
            NOT_FOUND, TMS_TEST_PLAN_NOT_FOUND_BY_ID.formatted(testPlanId, projectId)));

    if (testPlan.getMilestone() == null
        || !Objects.equals(testPlan.getMilestone().getId(), milestoneId)) {
      throw new ReportPortalException(NOT_FOUND,
          TMS_TEST_PLAN_IN_MILESTONE.formatted(testPlanId, milestoneId));
    }
    if (Objects.equals(milestoneId, targetMilestoneId)) {
      throw new ReportPortalException(BAD_REQUEST_ERROR, TARGET_MILESTONE_IS_SOURCE);
    }
    verifyMilestoneExists(projectId, targetMilestoneId);
    if (testPlanRepository.existsOtherByNameInMilestone(projectId, targetMilestoneId,
        testPlan.getName(), testPlanId)) {
      throw new ReportPortalException(RESOURCE_ALREADY_EXISTS,
          TMS_TEST_PLAN_NAME_IN_MILESTONE.formatted(testPlan.getName(), targetMilestoneId));
    }

    testPlan.setMilestone(tmsMilestoneRepository.getReferenceById(targetMilestoneId));
  }

  @Override
  @Transactional(readOnly = true)
  public List<TmsTestPlanRS> getByMilestoneId(Long projectId, Long milestoneId) {
    var testPlanIds = testPlanRepository.findIdsByProjectIdAndMilestoneId(
        projectId, milestoneId
    );

    if (testPlanIds.isEmpty()) {
      return List.of();
    }

    var testPlans = testPlanRepository
        .findByIdsWithAttributes(testPlanIds)
        .stream()
        .collect(Collectors.toMap(TmsTestPlan::getId, Function.identity()));

    var orderedTestPlans = tmsTestPlanExecutionService.enrichWithStatistics(
        testPlanIds
            .stream()
            .map(testPlans::get)
            .toList()
    );

    return tmsTestPlanMapper
        .convertTmsTestPlansWithStatisticToRS(orderedTestPlans);
  }

  @Override
  public Map<Long, List<TmsTestPlanRS>> getByMilestoneIds(Long projectId, List<Long> milestoneIds) {
    var testPlanIds = testPlanRepository.findIdsByProjectIdAndMilestoneIds(
        projectId, milestoneIds
    );

    if (testPlanIds.isEmpty()) {
      return Map.of();
    }

    var testPlans = testPlanRepository
        .findByIdsWithAttributes(testPlanIds)
        .stream()
        .collect(Collectors.toMap(TmsTestPlan::getId, Function.identity()));

    var orderedTestPlans = tmsTestPlanExecutionService.enrichWithStatistics(
        testPlanIds
            .stream()
            .map(testPlans::get)
            .toList()
    );

    return tmsTestPlanMapper
        .convertTmsTestPlansWithStatisticToMap(orderedTestPlans);
  }

  @Override
  @Transactional
  public List<DuplicateTmsTestPlanRS> duplicateTestPlansInMilestone(
      MembershipDetails membershipDetails,
      ReportPortalUser user, Long sourceMilestoneId, Long targetMilestoneId) {
    var projectId = membershipDetails.getProjectId();
    var testPlanIds = testPlanRepository.findIdsByProjectIdAndMilestoneId(
        projectId, sourceMilestoneId
    );

    if (testPlanIds.isEmpty()) {
      return List.of();
    }
    var result = new ArrayList<DuplicateTmsTestPlanRS>();
    for (var testPlanId : testPlanIds) {
      var duplicatedTestPlanRS = duplicate(membershipDetails, user, testPlanId, targetMilestoneId);
      result.add(duplicatedTestPlanRS);
    }
    return result;
  }

  @Override
  @Transactional
  public void addTestPlanMilestone(Long projectId, Long milestoneId, Long testPlanId) {
    verifyMilestoneExists(projectId, milestoneId);
    verifyTestPlanExists(projectId, testPlanId);

    testPlanRepository.addTestPlanToMilestone(milestoneId, testPlanId,
        projectId);
  }

  @Override
  @Transactional
  public void deleteTestPlansByMilestoneId(Long projectId, Long milestoneId) {
    verifyMilestoneExists(projectId, milestoneId);

    var testPlanIds = testPlanRepository.findIdsByProjectIdAndMilestoneId(projectId, milestoneId);

    if (testPlanIds.isEmpty()) {
      return;
    }

    launchRepository.clearTestPlanIdsByProjectIdAndTestPlanIds(projectId, testPlanIds);
    testPlanIds.forEach(tmsTestPlanAttributeService::deleteAllByTestPlanId);
    testPlanRepository.deleteByProjectIdAndMilestoneId(projectId, milestoneId);
  }

  private BatchTestCaseOperationResultRS processBatchTestCaseDuplication(
      MembershipDetails membershipDetails,
      ReportPortalUser user,
      Long newTestPlanId,
      List<Long> originalTestCaseIds) {
    if (originalTestCaseIds.isEmpty()) {
      return tmsTestPlanMapper.createFailedBatchResult(Collections.emptyList(),
          "No test cases to duplicate");
    }

    var projectId = membershipDetails.getProjectId();

    // Step 1: Duplicate test cases in batch
    var duplicationResult = tmsTestCaseService.duplicateTestCases(membershipDetails, user,
        originalTestCaseIds);

    // Step 2: Add successfully duplicated test cases to the new plan
    if (!duplicationResult.getSuccessTestCaseIds().isEmpty()) {
      var addToPlanResult = addTestCasesToPlan(projectId, newTestPlanId,
          duplicationResult.getSuccessTestCaseIds());
      return tmsTestPlanMapper.combineDuplicateTestPlanBatchResults(duplicationResult,
          addToPlanResult);
    }

    return duplicationResult;
  }

  @Override
  @Transactional(readOnly = true)
  public Page<TmsManualLaunchTestPlanRS> getTestPlanNames(Long projectId, String search,
      Pageable pageable) {
    var page = testPlanRepository
        .findIdAndNameByProjectIdAndSearch(projectId, search, pageable)
        .map(info -> TmsManualLaunchTestPlanRS.builder()
            .id(info.getId())
            .name(info.getName())
            .build());
    return PagedResourcesAssembler
        .<TmsManualLaunchTestPlanRS>pageConverter()
        .apply(page);
  }

  private void verifyMilestoneExistsIfPresent(Long projectId, TmsTestPlanRQ testPlanRQ) {
    if (testPlanRQ != null && testPlanRQ.getMilestoneId() != null) {
      verifyMilestoneExists(projectId, testPlanRQ.getMilestoneId());
    }
  }

  public void verifyMilestoneExists(Long projectId, Long milestoneId) {
    if (!tmsMilestoneRepository.existsByIdAndProjectId(milestoneId, projectId)) {
      throw new ReportPortalException(
          NOT_FOUND, TMS_MILESTONE_NOT_FOUND_BY_ID.formatted(milestoneId, projectId)
      );
    }
  }
}
