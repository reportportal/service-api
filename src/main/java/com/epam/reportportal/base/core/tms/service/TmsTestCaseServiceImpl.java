package com.epam.reportportal.base.core.tms.service;

import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestCaseCriteriaConstant.CRITERIA_TMS_TEST_CASE_PLAN_ID;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestCaseCriteriaConstant.CRITERIA_TMS_TEST_CASE_PROJECT_ID;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.NOT_FOUND;
import static java.util.Objects.nonNull;

import com.epam.reportportal.base.core.tms.TmsTestCasePriority;
import com.epam.reportportal.base.core.tms.dto.NewTestFolderRQ;
import com.epam.reportportal.base.core.tms.dto.PreparedTestCase;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseAttributeImportRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseAttributeRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseGenerationRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseImportParseResult;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseImportRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseInTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseMetricsRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCasePreparationForImportResult;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRS;
import com.epam.reportportal.base.core.tms.pipeline.TmsAutomationStateService;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDuplicateTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDuplicateTestCasesRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchPatchTestCaseAttributesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchPatchTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchPatchTestCasesRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchReorderTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationResultRS;
import com.epam.reportportal.base.core.tms.mapper.TmsTestCaseActivityResourceMapper;
import com.epam.reportportal.base.core.tms.event.TmsTestCasesLifecycleChangedEvent;
import com.epam.reportportal.base.core.tms.mapper.TmsTestCaseMapper;
import com.epam.reportportal.base.core.tms.mapper.factory.TmsTestCaseExporterFactory;
import com.epam.reportportal.base.core.tms.mapper.factory.TmsTestCaseImporterFactory;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterCondition;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestPlanTestCaseRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.filterable.TmsTestCaseFilterableRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCase;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseExecution;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseVersion;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestFolder;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.enums.TmsTestCaseOrigin;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.enums.TmsTestCaseStatus;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.Page;
import com.epam.reportportal.base.util.PageableUtils;
import com.epam.reportportal.base.ws.converter.PagedResourcesAssembler;
import com.google.common.collect.Lists;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
@Valid
@Slf4j
public class TmsTestCaseServiceImpl implements TmsTestCaseService {

  private static final String TEST_CASE_NOT_FOUND_BY_ID = "Test Case with id: %d for projectId: %d";
  private static final String TEST_CASE_NOT_FOUND_IN_TEST_PLAN = "Test Case with id: %d for projectId: %d in test plan: %d";
  private static final String TEST_CASES_NOT_FOUND_BY_IDS = "Test Cases with ids: %s for projectId: %d";
  private static final String TEST_FOLDER_NOT_FOUND_BY_ID =
      "Test Folder with id: %d for project: %d";

  private static final int EXPORT_CHUNK_SIZE = 500;

  @PersistenceContext
  private EntityManager entityManager;

  private final TmsTestCaseMapper tmsTestCaseMapper;
  private final TmsTestCaseRepository tmsTestCaseRepository;
  private final TmsTestCaseFilterableRepository tmsTestCaseFilterableRepository;
  private final TmsTestCaseAttributeService tmsTestCaseAttributeService;
  private final TmsTestCaseVersionService tmsTestCaseVersionService;
  private final TmsTestCaseImporterFactory importerFactory;
  private final TmsTestCaseExporterFactory exporterFactory;
  private final TmsTestPlanTestCaseRepository tmsTestPlanTestCaseRepository;
  private final ApplicationEventPublisher eventPublisher;
  private final TmsTestCaseActivityResourceMapper tmsTestCaseActivityResourceMapper;
  private final TmsTestCaseSelectionResolver tmsTestCaseSelectionResolver;
  private final TmsTestCaseQualityService tmsTestCaseQualityService;
  private final TmsTestCaseReadyEligibilityService tmsTestCaseReadyEligibilityService;
  private final TmsAutomationStateService tmsAutomationStateService;
  private final TmsTestCaseLifecycleService tmsTestCaseLifecycleService;

  private TmsTestFolderService tmsTestFolderService;
  private TmsTestCaseExecutionService tmsTestCaseExecutionService;
  private TmsManualLaunchService tmsManualLaunchService;
  private TmsAttributeService tmsAttributeService;

  @Autowired
  public void setTmsTestFolderService(
      TmsTestFolderService tmsTestFolderService) {
    this.tmsTestFolderService = tmsTestFolderService;
  }

  @Autowired
  public void setTmsTestCaseExecutionService(
      TmsTestCaseExecutionService tmsTestCaseExecutionService) {
    this.tmsTestCaseExecutionService = tmsTestCaseExecutionService;
  }

  @Autowired
  public void setTmsManualLaunchService(
      TmsManualLaunchService tmsManualLaunchService) {
    this.tmsManualLaunchService = tmsManualLaunchService;
  }

  @Autowired
  public void setTmsAttributeService(TmsAttributeService tmsAttributeService) {
    this.tmsAttributeService = tmsAttributeService;
  }

  @Override
  @Transactional(readOnly = true)
  public List<TmsTestCaseRS> getTestCaseByProjectId(long projectId) {
    return tmsTestCaseRepository
        .findByProjectId(projectId)
        .stream()
        .map(tmsTestCaseMapper::convert)
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public TmsTestCaseRS getById(long projectId, Long testCaseId) {
    return getById(projectId, testCaseId, true);
  }

  @Override
  @Transactional(readOnly = true)
  public TmsTestCaseRS getById(long projectId, Long testCaseId, boolean includeLastExecution) {
    var testCase = tmsTestCaseRepository
        .findByProjectIdAndId(projectId, testCaseId)
        .orElseThrow(() -> new ReportPortalException(
            NOT_FOUND, TEST_CASE_NOT_FOUND_BY_ID.formatted(testCaseId, projectId))
        );
    var defaultVersion = tmsTestCaseVersionService.getDefaultVersion(testCaseId);
    var metrics = tmsTestCaseQualityService.buildMetrics(defaultVersion);
    var response = includeLastExecution
        ? tmsTestCaseMapper.convert(testCase, defaultVersion,
            tmsTestCaseExecutionService.getLastTestCaseExecution(testCaseId), metrics)
        : tmsTestCaseMapper.convert(testCase, defaultVersion, metrics);
    withUnsentReviewComments(Collections.singletonList(response));
    withAutomationState(projectId, Collections.singletonList(response));
    withMadeReadyBy(Collections.singletonList(response));
    return response;
  }

  /**
   * Sets {@code madeReadyBy} on the Ready responses; a Draft case, or one made Ready before the history existed,
   * keeps it absent.
   */
  private void withMadeReadyBy(Collection<TmsTestCaseRS> responses) {
    var ready = responses.stream()
        .filter(Objects::nonNull)
        .filter(response -> response.getId() != null
            && response.getStatus() == com.epam.reportportal.base.core.tms.dto.TmsTestCaseStatus.READY)
        .toList();
    var madeReadyBy = tmsTestCaseLifecycleService.madeReadyBy(ready.stream().map(TmsTestCaseRS::getId).toList());
    ready.forEach(response -> response.setMadeReadyBy(madeReadyBy.get(response.getId())));
  }

  /**
   * Sets {@code unsentReviewComments} on the given responses; a case with no unsent comment keeps it absent.
   */
  private void withUnsentReviewComments(Collection<TmsTestCaseRS> responses) {
    var present = responses.stream().filter(Objects::nonNull).toList();
    var unsentByCaseId = tmsTestCaseReadyEligibilityService.countUnsentComments(
        present.stream().map(TmsTestCaseRS::getId).filter(Objects::nonNull).toList());
    present.forEach(response -> response.setUnsentReviewComments(unsentByCaseId.get(response.getId())));
  }

  /**
   * Sets {@code automationState} on the given responses; a project without a pipeline keeps it absent.
   */
  private void withAutomationState(long projectId, Collection<TmsTestCaseRS> responses) {
    var present = responses.stream().filter(Objects::nonNull).toList();
    var states = tmsAutomationStateService.statesFor(projectId,
        present.stream().map(TmsTestCaseRS::getId).filter(Objects::nonNull).toList());
    present.forEach(response -> response.setAutomationState(states.get(response.getId())));
  }

  @Override
  @Transactional
  public TmsTestCaseRS applyGeneration(Long projectId, Long testCaseId, TmsTestCaseGenerationRQ rq) {
    var testCase = tmsTestCaseRepository
        .findByProjectIdAndId(projectId, testCaseId)
        .orElseThrow(() -> new ReportPortalException(
            NOT_FOUND, TEST_CASE_NOT_FOUND_BY_ID.formatted(testCaseId, projectId)));
    // Resolved inside the same transaction as the writes below, so a concurrent content edit
    // can't create a newer default version between this lookup and the writes that follow.
    var defaultVersion = tmsTestCaseVersionService.getDefaultVersion(testCaseId);

    tmsTestCaseQualityService.applyQualityScores(projectId, defaultVersion, rq.getQualityScores());
    tmsTestCaseQualityService.applyGenerationMetadata(defaultVersion, rq.getGeneration());

    // origin only ratchets MANUAL -> AI, never back; this endpoint IS the AI signal, so there's
    // no "explicit status override" input here (unlike create/patch) - it always defaults DRAFT.
    if (testCase.getOrigin() == TmsTestCaseOrigin.MANUAL
        && tmsTestCaseQualityService.hasAiSignal(rq.getQualityScores(), rq.getGeneration())) {
      var statusBefore = testCase.getStatus();
      testCase.setOrigin(TmsTestCaseOrigin.AI);
      testCase.setStatus(TmsTestCaseStatus.DRAFT);
      tmsTestCaseRepository.save(testCase);
      tmsTestCaseLifecycleService.onStatusChanged(testCase, statusBefore,
          TmsTestCaseLifecycleService.Actor.pipeline("Uploaded by the pipeline"));
      publishLifecycleChanged(List.of(testCase.getId()));
    }

    return tmsTestCaseMapper.convert(
        testCase, defaultVersion,
        tmsTestCaseExecutionService.getLastTestCaseExecution(testCaseId),
        tmsTestCaseQualityService.buildMetrics(defaultVersion));
  }

  @Override
  @Transactional
  public boolean applyAutoReady(Long projectId, Long testCaseId, int threshold) {
    var testCase = tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId).orElse(null);
    if (testCase == null || !isAutoReadyCandidate(testCase) || !tmsTestCaseReadyEligibilityService.canBecomeReady(testCaseId)) {
      return false;
    }
    var defaultVersion = tmsTestCaseVersionService.getDefaultVersion(testCaseId);
    var metrics = tmsTestCaseQualityService.buildMetrics(defaultVersion);
    if (metrics == null || metrics.getOverallScore() == null || metrics.isObsolete()
        || metrics.getOverallScore() < threshold) {
      return false;
    }
    testCase.setStatus(TmsTestCaseStatus.READY);
    tmsTestCaseLifecycleService.onStatusChanged(testCase, TmsTestCaseStatus.DRAFT,
        TmsTestCaseLifecycleService.Actor.autoReady(metrics.getOverallScore(), threshold));
    tmsTestCaseRepository.save(testCase);
    publishLifecycleChanged(List.of(testCaseId));
    return true;
  }

  /**
   * Records a status change made through PUT or PATCH: approving a Draft case is "Approved", any other change of the
   * status is "Status changed", by the user who made the request.
   */
  private void recordStatusChange(TmsTestCase testCase, TmsTestCaseStatus before, ReportPortalUser user) {
    if (before == testCase.getStatus()) {
      return;
    }
    var reason = before == TmsTestCaseStatus.DRAFT && testCase.getStatus() == TmsTestCaseStatus.READY
        ? "Approved" : "Status changed";
    tmsTestCaseLifecycleService.onStatusChanged(testCase, before,
        TmsTestCaseLifecycleService.Actor.user(user == null ? null : user.getUserId(),
            user == null ? null : user.getUsername(), reason));
  }

  /**
   * Auto-Ready only promotes: an AI-generated case still waiting for review. Manual cases and
   * cases that are already Ready (e.g. approved by a human) are never touched.
   */
  private boolean isAutoReadyCandidate(TmsTestCase testCase) {
    return testCase.getOrigin() == TmsTestCaseOrigin.AI && testCase.getStatus() == TmsTestCaseStatus.DRAFT;
  }

  @Override
  @Transactional
  public int applyAutoReadyBatch(Long projectId, Collection<TmsTestCase> testCases, int threshold) {
    var blockedByReview = tmsTestCaseReadyEligibilityService.findCasesThatCannotBecomeReady(
        testCases.stream().map(TmsTestCase::getId).toList());
    var candidates = testCases.stream()
        .filter(this::isAutoReadyCandidate)
        .filter(testCase -> !blockedByReview.contains(testCase.getId()))
        .toList();
    if (candidates.isEmpty()) {
      return 0;
    }
    var testCaseIds = candidates.stream().map(TmsTestCase::getId).toList();
    var defaultVersionsByTestCaseId = tmsTestCaseVersionService.getDefaultVersions(testCaseIds);
    var metricsByVersionId = tmsTestCaseQualityService.buildMetricsBatch(defaultVersionsByTestCaseId.values());

    var toSave = new ArrayList<TmsTestCase>();
    for (var testCase : candidates) {
      var defaultVersion = defaultVersionsByTestCaseId.get(testCase.getId());
      var metrics = defaultVersion == null ? null : metricsByVersionId.get(defaultVersion.getId());
      if (metrics == null || metrics.getOverallScore() == null || metrics.isObsolete()
          || metrics.getOverallScore() < threshold) {
        continue;
      }
      testCase.setStatus(TmsTestCaseStatus.READY);
      tmsTestCaseLifecycleService.onStatusChanged(testCase, TmsTestCaseStatus.DRAFT,
          TmsTestCaseLifecycleService.Actor.autoReady(metrics.getOverallScore(), threshold));
      toSave.add(testCase);
    }
    if (!toSave.isEmpty()) {
      tmsTestCaseRepository.saveAll(toSave);
      publishLifecycleChanged(toSave.stream().map(TmsTestCase::getId).toList());
    }
    return toSave.size();
  }

  @Override
  @Transactional(readOnly = true)
  public List<TmsTestCase> getEntitiesByDisplayIds(Long projectId, Collection<String> displayIds) {
    return tmsTestCaseRepository.findByProjectIdAndDisplayIdIn(projectId, displayIds);
  }

  @Override
  @Transactional
  public TmsTestCaseRS create(MembershipDetails membershipDetails,
      ReportPortalUser user,
      TmsTestCaseRQ tmsTestCaseRQ) {
    var projectId = membershipDetails.getProjectId();
    var tmsTestCase = tmsTestCaseMapper.convertFromRQ(projectId, tmsTestCaseRQ,
        getTestFolderId(
            projectId,
            tmsTestCaseRQ.getTestFolderId(),
            tmsTestCaseRQ.getTestFolder()
        )
    );
    // A manual create always starts READY; an explicit status still overrides that default.
    // origin/status for AI-authored cases is set separately via POST .../generation.
    if (tmsTestCaseRQ.getStatus() != null) {
      tmsTestCase.setStatus(TmsTestCaseStatus.valueOf(tmsTestCaseRQ.getStatus().name()));
    }

    tmsTestCaseRepository.save(tmsTestCase);

    if (CollectionUtils.isNotEmpty(tmsTestCaseRQ.getAttributes())) {
      tmsTestCaseAttributeService.createTestCaseAttributes(projectId, tmsTestCase,
          tmsTestCaseRQ.getAttributes());
    }

    var defaultVersion = tmsTestCaseVersionService.createDefaultTestCaseVersion(projectId,
        tmsTestCase,
        tmsTestCaseRQ.getManualScenario());

    publishTestCaseCreatedEvent(membershipDetails, user, tmsTestCase, defaultVersion);

    return tmsTestCaseMapper.convert(tmsTestCase, defaultVersion, tmsTestCaseQualityService.buildMetrics(defaultVersion));
  }

  @Override
  @Transactional
  public TmsTestCaseRS update(MembershipDetails membershipDetails,
      ReportPortalUser user, Long testCaseId, TmsTestCaseRQ tmsTestCaseRQ) {
    var projectId = membershipDetails.getProjectId();

    return tmsTestCaseRepository
        .findByProjectIdAndId(projectId, testCaseId)
        .map((var existingTestCase) -> {
          var beforeVersion = tmsTestCaseVersionService.getDefaultVersion(existingTestCase.getId());
          var before = tmsTestCaseActivityResourceMapper.buildActivityResource(existingTestCase,
              beforeVersion);

          var statusBefore = existingTestCase.getStatus();
          var folderIdBefore = existingTestCase.getTestFolder().getId();
          var targetFolderId = getTestFolderId(projectId, tmsTestCaseRQ.getTestFolderId(),
              tmsTestCaseRQ.getTestFolder());
          lockFoldersIfMoved(projectId, folderIdBefore, targetFolderId);
          tmsTestCaseMapper.update(existingTestCase,
              tmsTestCaseMapper.convertFromRQ(projectId, tmsTestCaseRQ, targetFolderId));
          resetPositionIfFolderChanged(existingTestCase, folderIdBefore);
          recordStatusChange(existingTestCase, statusBefore, user);

          tmsTestCaseAttributeService.updateTestCaseAttributes(projectId, existingTestCase,
              tmsTestCaseRQ.getAttributes());

          var defaultVersion = tmsTestCaseVersionService.updateDefaultTestCaseVersion(
              projectId,
              existingTestCase,
              tmsTestCaseRQ.getManualScenario());

          var lastTestCaseExecution = tmsTestCaseExecutionService.getLastTestCaseExecution(
              existingTestCase.getId()
          );

          var after = tmsTestCaseActivityResourceMapper.buildActivityResource(existingTestCase,
              defaultVersion);

          tmsTestCaseActivityResourceMapper
              .buildTestCaseFieldChangedEvents(
                  membershipDetails,
                  user,
                  before,
                  after)
              .forEach(eventPublisher::publishEvent);
          publishLifecycleChanged(List.of(existingTestCase.getId()));

          var response = tmsTestCaseMapper.convert(
              existingTestCase, defaultVersion, lastTestCaseExecution,
              tmsTestCaseQualityService.buildMetrics(defaultVersion)
          );
          // Last step: writing the custom order clears the persistence context
          appendToCustomOrderIfMoved(projectId, existingTestCase, folderIdBefore);
          return response;
        })
        .orElseGet(() -> create(membershipDetails, user, tmsTestCaseRQ));
  }

  @Override
  @Transactional
  public TmsTestCaseRS patch(MembershipDetails membershipDetails,
      ReportPortalUser user, Long testCaseId, TmsTestCaseRQ tmsTestCaseRQ) {
    var projectId = membershipDetails.getProjectId();
    return tmsTestCaseRepository
        .findByProjectIdAndId(projectId, testCaseId)
        .map((var existingTestCase) -> {
          if (tmsTestCaseRQ.getStatus() == com.epam.reportportal.base.core.tms.dto.TmsTestCaseStatus.READY
              && existingTestCase.getStatus() == TmsTestCaseStatus.DRAFT) {
            // Approve: a Draft case with unsent review comments or a running fix round cannot be approved
            tmsTestCaseReadyEligibilityService.assertCanBecomeReady(existingTestCase.getId());
          }
          var beforeVersion = tmsTestCaseVersionService.getDefaultVersion(existingTestCase.getId());
          var before = tmsTestCaseActivityResourceMapper.buildActivityResource(existingTestCase,
              beforeVersion);

          var statusBefore = existingTestCase.getStatus();
          var folderIdBefore = existingTestCase.getTestFolder().getId();
          var targetFolderId = getTestFolderId(projectId, tmsTestCaseRQ.getTestFolderId(),
              tmsTestCaseRQ.getTestFolder());
          lockFoldersIfMoved(projectId, folderIdBefore, targetFolderId);
          tmsTestCaseMapper.patch(existingTestCase,
              tmsTestCaseMapper.convertFromPatchRQ(projectId, tmsTestCaseRQ, targetFolderId));
          resetPositionIfFolderChanged(existingTestCase, folderIdBefore);
          recordStatusChange(existingTestCase, statusBefore, user);

          tmsTestCaseAttributeService.patchTestCaseAttributes(projectId, existingTestCase,
              tmsTestCaseRQ.getAttributes());

          var defaultVersion = tmsTestCaseVersionService.patchDefaultTestCaseVersion(
              projectId,
              existingTestCase,
              tmsTestCaseRQ.getManualScenario());

          var lastTestCaseExecution = tmsTestCaseExecutionService.getLastTestCaseExecution(
              existingTestCase.getId()
          );

          var after = tmsTestCaseActivityResourceMapper.buildActivityResource(existingTestCase,
              defaultVersion);

          tmsTestCaseActivityResourceMapper
              .buildTestCaseFieldChangedEvents(
                  membershipDetails,
                  user,
                  before,
                  after)
              .forEach(eventPublisher::publishEvent);
          publishLifecycleChanged(List.of(existingTestCase.getId()));

          var response = tmsTestCaseMapper.convert(
              existingTestCase, defaultVersion, lastTestCaseExecution,
              tmsTestCaseQualityService.buildMetrics(defaultVersion)
          );
          // Last step: writing the custom order clears the persistence context
          appendToCustomOrderIfMoved(projectId, existingTestCase, folderIdBefore);
          return response;
        })
        .orElseThrow(() -> new ReportPortalException(
            NOT_FOUND, TEST_CASE_NOT_FOUND_BY_ID.formatted(testCaseId, projectId))
        );
  }

  @Override
  @Transactional
  public void delete(MembershipDetails membershipDetails, ReportPortalUser user, Long testCaseId) {
    var tmsTestCase = tmsTestCaseRepository.findByProjectIdAndId(
            membershipDetails.getProjectId(), testCaseId)
        .orElseThrow(() -> new ReportPortalException(NOT_FOUND,
            TEST_CASE_NOT_FOUND_BY_ID.formatted(testCaseId, membershipDetails.getProjectId()))
        );
    publishLifecycleChanged(List.of(testCaseId));
    tmsTestCaseAttributeService.deleteAllByTestCaseId(testCaseId);
    tmsTestCaseVersionService.deleteAllByTestCaseId(testCaseId);
    tmsTestPlanTestCaseRepository.deleteAllByTestCaseId(testCaseId);
    tmsTestCaseRepository.delete(tmsTestCase);

    eventPublisher.publishEvent(
        tmsTestCaseActivityResourceMapper.buildTestCaseDeletedEvent(membershipDetails, user,
            testCaseId)
    );
  }

  @Override
  @Transactional
  public void deleteByTestFolderId(MembershipDetails membershipDetails,
      ReportPortalUser user, long folderId) {
    var projectId = membershipDetails.getProjectId();
    var testCaseIds = Optional
        .ofNullable(tmsTestCaseRepository.findIdsByProjectIdAndTestFolderId(projectId, folderId))
        .orElseGet(ArrayList::new);
    publishLifecycleChanged(testCaseIds);
    tmsTestCaseAttributeService.deleteAllByTestFolderId(projectId, folderId);
    tmsTestCaseVersionService.deleteAllByTestFolderId(projectId, folderId);
    tmsTestPlanTestCaseRepository.deleteAllByTestFolderId(projectId, folderId);
    tmsTestCaseRepository.deleteTestCasesByFolderId(projectId, folderId);
    testCaseIds.forEach(testCaseId -> eventPublisher.publishEvent(
        tmsTestCaseActivityResourceMapper.buildTestCaseDeletedEvent(membershipDetails, user,
            testCaseId)
    ));
  }

  @Override
  @Transactional
  public void delete(MembershipDetails membershipDetails, ReportPortalUser user,
      @Valid BatchDeleteTestCasesRQ deleteRequest) {
    var testCaseIds = tmsTestCaseSelectionResolver.resolveForEdit(
        membershipDetails.getProjectId(), deleteRequest);
    validateTestCasesExist(membershipDetails.getProjectId(), testCaseIds);
    publishLifecycleChanged(testCaseIds);
    tmsTestCaseAttributeService.deleteAllByTestCaseIds(testCaseIds);
    tmsTestCaseVersionService.deleteAllByTestCaseIds(testCaseIds);
    tmsTestPlanTestCaseRepository.deleteAllByTestCaseIds(testCaseIds);
    tmsTestCaseRepository.deleteAllByTestCaseIds(
        membershipDetails.getProjectId(), testCaseIds
    );
    testCaseIds.forEach(testCaseId -> eventPublisher.publishEvent(
        tmsTestCaseActivityResourceMapper.buildTestCaseDeletedEvent(membershipDetails, user,
            testCaseId)
    ));
  }

  @Override
  @Transactional
  public BatchPatchTestCasesRS patch(long projectId,
      @Valid BatchPatchTestCasesRQ patchRequest) {
    var testCaseIds = tmsTestCaseSelectionResolver.resolveForEdit(projectId, patchRequest);
    validateTestCasesExist(projectId, testCaseIds);
    Long testFolderId = null;
    if (nonNull(patchRequest.getTestFolderId())
        || (nonNull(patchRequest.getTestFolder())
        && nonNull(patchRequest.getTestFolder().getName()))) {
      testFolderId = tmsTestFolderService.resolveTargetFolderId(
          projectId, patchRequest.getTestFolderId(), patchRequest.getTestFolder()
      );
    }
    var priority = StringUtils.isNotBlank(patchRequest.getPriority())
        ? TmsTestCasePriority.normalize(patchRequest.getPriority())
        : null;
    if (nonNull(testFolderId)
        || nonNull(priority)) {
      if (nonNull(testFolderId)) {
        var affectedFolderIds = new HashSet<>(
            tmsTestCaseRepository.findTestFolderIdsByProjectIdAndIds(projectId, testCaseIds));
        affectedFolderIds.add(testFolderId);
        tmsTestCaseRepository.lockTestFoldersForCustomOrder(projectId, affectedFolderIds);
      }
      var movedInIds = nonNull(testFolderId)
          ? findIdsOutsideFolder(projectId, testFolderId, testCaseIds)
          : List.<Long>of();
      tmsTestCaseRepository.patch(projectId,
          testCaseIds,
          testFolderId,
          priority);
      if (!movedInIds.isEmpty()) {
        appendToCustomOrder(projectId, testFolderId, movedInIds);
      }
    }
    var response = tmsTestCaseMapper.toBatchPatchTestCasesRS(testFolderId, patchRequest);
    if (patchRequest.getSelection() != null) {
      response.setTestCaseIds(testCaseIds);
    }
    return response;
  }

  @Override
  @Transactional
  public void reorder(long projectId, long testFolderId,
      @Valid BatchReorderTestCasesRQ reorderRequest) {
    if (!Boolean.TRUE.equals(tmsTestFolderService.existsById(projectId, testFolderId))) {
      throw new ReportPortalException(
          NOT_FOUND, TEST_FOLDER_NOT_FOUND_BY_ID.formatted(testFolderId, projectId));
    }
    var beforeId = reorderRequest.getBeforeTestCaseId();
    var afterId = reorderRequest.getAfterTestCaseId();
    if (nonNull(beforeId) == nonNull(afterId)) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "Exactly one of beforeTestCaseId and afterTestCaseId must be provided");
    }
    var anchorId = nonNull(beforeId) ? beforeId : afterId;
    var movedIds = new HashSet<>(reorderRequest.getTestCaseIds());
    if (movedIds.size() != reorderRequest.getTestCaseIds().size()) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "testCaseIds must not contain duplicates");
    }
    if (movedIds.contains(anchorId)) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "Test case %s cannot be moved relative to itself".formatted(anchorId));
    }

    tmsTestCaseRepository.lockTestFoldersForCustomOrder(projectId, List.of(testFolderId));
    var currentOrder = tmsTestCaseRepository.findIdsInCustomOrderForUpdate(projectId,
        testFolderId);
    var folderIds = new HashSet<>(currentOrder);
    var notInFolder = reorderRequest.getTestCaseIds().stream()
        .filter(id -> !folderIds.contains(id))
        .collect(Collectors.toList());
    if (!folderIds.contains(anchorId)) {
      notInFolder.add(anchorId);
    }
    if (!notInFolder.isEmpty()) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "Test cases %s are not in test folder %d".formatted(notInFolder, testFolderId));
    }

    // The moved test cases keep their current relative order
    var movedBlock = currentOrder.stream().filter(movedIds::contains).toList();
    var newOrder = new ArrayList<Long>(currentOrder.size());
    for (var id : currentOrder) {
      if (movedIds.contains(id)) {
        continue;
      }
      if (id.equals(beforeId)) {
        newOrder.addAll(movedBlock);
      }
      newOrder.add(id);
      if (id.equals(afterId)) {
        newOrder.addAll(movedBlock);
      }
    }
    tmsTestCaseRepository.updatePositions(projectId, testFolderId, newOrder);
  }

  /**
   * A test case that moves to another folder loses its place in the custom order of the old
   * folder. {@link #appendToCustomOrderIfMoved} then puts it at the end of the new folder.
   */
  private static void resetPositionIfFolderChanged(TmsTestCase testCase, Long folderIdBefore) {
    if (isMovedToAnotherFolder(testCase, folderIdBefore)) {
      testCase.setPosition(null);
    }
  }

  /**
   * Locks the old and the new folder of a test case that moves, before the test case row is
   * changed, so the lock order is the same as in the batch move.
   */
  private void lockFoldersIfMoved(long projectId, Long folderIdBefore, Long targetFolderId) {
    if (nonNull(targetFolderId) && !Objects.equals(folderIdBefore, targetFolderId)) {
      tmsTestCaseRepository.lockTestFoldersForCustomOrder(projectId,
          List.of(folderIdBefore, targetFolderId));
    }
  }

  private static boolean isMovedToAnotherFolder(TmsTestCase testCase, Long folderIdBefore) {
    return nonNull(testCase.getTestFolder())
        && !Objects.equals(folderIdBefore, testCase.getTestFolder().getId());
  }

  /**
   * Puts a test case that moved to another folder at the end of that folder's custom order. Call
   * it as the last step: writing the order clears the persistence context.
   */
  private void appendToCustomOrderIfMoved(long projectId, TmsTestCase testCase,
      Long folderIdBefore) {
    if (isMovedToAnotherFolder(testCase, folderIdBefore)) {
      appendToCustomOrder(projectId, testCase.getTestFolder().getId(),
          List.of(testCase.getId()));
    }
  }

  /**
   * Returns the test cases of the request that are not in the folder yet, in request order.
   */
  private List<Long> findIdsOutsideFolder(long projectId, long testFolderId,
      List<Long> testCaseIds) {
    var idsInFolder = new HashSet<>(
        tmsTestCaseRepository.findIdsInCustomOrderForUpdate(projectId, testFolderId));
    return testCaseIds.stream()
        .distinct()
        .filter(id -> !idsInFolder.contains(id))
        .toList();
  }

  /**
   * Puts test cases that were moved in from other folders strictly at the end of the folder's
   * custom order, after all test cases that were there before, ordered or not. The folder is
   * renumbered, so the test cases without a position keep their place before the moved ones.
   *
   * @param projectId    the project ID
   * @param testFolderId the folder the test cases were moved to
   * @param movedInIds   the moved test cases, in the order they are appended
   */
  private void appendToCustomOrder(long projectId, long testFolderId, List<Long> movedInIds) {
    tmsTestCaseRepository.lockTestFoldersForCustomOrder(projectId, List.of(testFolderId));
    var movedIn = new HashSet<>(movedInIds);
    var newOrder = new ArrayList<Long>();
    tmsTestCaseRepository.findIdsInCustomOrderForUpdate(projectId, testFolderId).stream()
        .filter(id -> !movedIn.contains(id))
        .forEach(newOrder::add);
    newOrder.addAll(movedInIds);
    tmsTestCaseRepository.updatePositions(projectId, testFolderId, newOrder);
  }

  @Override
  @Transactional
  public List<TmsTestFolderRS> importFromFile(
      MembershipDetails membershipDetails,
      ReportPortalUser user,
      Long testFolderId,
      String testFolderName,
      MultipartFile file) {

    var projectId = membershipDetails.getProjectId();

    // 1. Parse file
    var parseResult = parseImportFile(file);
    validateParseResult(parseResult);

    // 2. Resolve base folder
    var baseFolderId = resolveBaseFolderIdForImport(projectId, testFolderId, testFolderName);

    var affectedFolderIds = new HashSet<Long>();
    affectedFolderIds.add(baseFolderId);

    // 3. Single pass: collect paths, keys, and validate
    var preparationResult = prepareTestCasesForImport(parseResult.getTestCases(), baseFolderId);

    // 4. Batch resolve folders and attributes
    var pathToFolderId = tmsTestFolderService.resolveFolderPathsBatch(
        projectId, baseFolderId, preparationResult.getUniquePaths());
    affectedFolderIds.addAll(pathToFolderId.values());

    var keyToAttributeId = tmsAttributeService.resolveAttributes(
        projectId, preparationResult.getUniqueAttributeKeys());

    // 5. Assign resolved folder IDs
    assignFolderIds(preparationResult.getPreparedTestCases(), baseFolderId, pathToFolderId);

    // 6. Validate all have folders
    validateFolderAssignment(preparationResult.getPreparedTestCases());

    // 7. Batch create all test cases
    importTestCases(membershipDetails, user, preparationResult.getPreparedTestCases(),
        keyToAttributeId);

    return tmsTestFolderService.getFoldersWithCountByIds(projectId, affectedFolderIds);
  }

  private TmsTestCasePreparationForImportResult prepareTestCasesForImport(
      List<TmsTestCaseImportRQ> testCases,
      Long baseFolderId) {

    var result = new TmsTestCasePreparationForImportResult();

    for (int i = 0; i < testCases.size(); i++) {
      var testCase = testCases.get(i);
      int rowNumber = i + 2;

      // Validate required fields
      if (StringUtils.isBlank(testCase.getName())) {
        result.addError("Row " + rowNumber + ": missing required field 'summary'");
        continue;
      }

      // Compute path key once
      var folderPath = testCase.getFolderPath();
      String pathKey = null;
      if (folderPath != null && !folderPath.isEmpty()) {
        pathKey = String.join("/", folderPath);
        result.addUniquePath(folderPath);
      } else if (baseFolderId == null) {
        result.addError("Row " + rowNumber + " ('" + testCase.getName()
            + "'): no target folder specified");
        continue;
      }

      // Collect attribute keys
      result.addAttributeKeys(testCase.getAttributes());

      // Add prepared test case
      result.addPreparedTestCase(PreparedTestCase.builder()
          .testCase(testCase)
          .rowNumber(rowNumber)
          .pathKey(pathKey)
          .build());
    }

    if (result.hasErrors()) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "Validation failed:\n  - " + String.join("\n  - ", result.getValidationErrors()));
    }

    return result;
  }

  private void assignFolderIds(
      List<PreparedTestCase> preparedTestCases,
      Long baseFolderId,
      Map<String, Long> pathToFolderId) {

    for (var prepared : preparedTestCases) {
      if (prepared.getPathKey() != null) {
        prepared.setFolderId(pathToFolderId.get(prepared.getPathKey()));
      } else {
        prepared.setFolderId(baseFolderId);
      }
    }
  }

  private void validateFolderAssignment(List<PreparedTestCase> preparedTestCases) {
    var errors = preparedTestCases.stream()
        .filter(p -> p.getFolderId() == null)
        .map(p -> "Row " + p.getRowNumber() + " ('" + p.getTestCase().getName()
            + "'): failed to resolve folder")
        .toList();

    if (!errors.isEmpty()) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "Folder resolution failed:\n  - " + String.join("\n  - ", errors));
    }
  }

  private List<Long> importTestCases(
      MembershipDetails membershipDetails,
      ReportPortalUser user,
      List<PreparedTestCase> preparedTestCases,
      Map<String, Long> keyToAttributeId) {

    var projectId = membershipDetails.getProjectId();

    // 1. Create all test case entities
    var testCaseEntities = preparedTestCases.stream()
        .map(prepared -> tmsTestCaseMapper.convertFromImportRQ(
            projectId,
            prepared.getTestCase(),
            prepared.getFolderId()))
        .toList();

    // 2. Batch save all test cases
    var savedTestCases = tmsTestCaseRepository.saveAll(testCaseEntities);

    for (int i = 0; i < savedTestCases.size(); i++) {
      var savedTestCase = savedTestCases.get(i);
      var importRQ = preparedTestCases.get(i).getTestCase();

      if (importRQ.getAttributes() != null) {
        createAttributesFromImport(savedTestCase, importRQ.getAttributes(), keyToAttributeId);
      }
    }

    var manualScenarioRQs = preparedTestCases.stream()
        .map(prepared -> prepared.getTestCase().getManualScenario())
        .toList();

    var defaultVersions = tmsTestCaseVersionService.createDefaultTestCaseVersionsBatch(
        projectId, savedTestCases, manualScenarioRQs);

    for (int i = 0; i < savedTestCases.size(); i++) {
      var savedTestCase = savedTestCases.get(i);
      var defaultVersion = defaultVersions.get(i);

      var resource = tmsTestCaseActivityResourceMapper.buildActivityResource(savedTestCase,
          defaultVersion);
      var event = tmsTestCaseActivityResourceMapper.buildTestCaseImportedEvent(membershipDetails,
          user, resource);
      eventPublisher.publishEvent(event);
    }

    return savedTestCases
        .stream()
        .map(TmsTestCase::getId)
        .toList();
  }

  private TmsTestCaseImportParseResult parseImportFile(MultipartFile file) {
    var importer = importerFactory.getImporter(file.getOriginalFilename());

    try (var inputStream = file.getInputStream()) {
      return importer.parse(inputStream);
    } catch (IOException e) {
      log.error("Failed to read file: {}", file.getOriginalFilename(), e);
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "Failed to read file: " + e.getMessage());
    } catch (IllegalArgumentException e) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR, e.getMessage());
    }
  }

  private void validateParseResult(TmsTestCaseImportParseResult parseResult) {
    if (parseResult.isEmpty()) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "File contains no valid data rows to import");
    }
  }

  private void createAttributesFromImport(
      TmsTestCase testCase,
      List<TmsTestCaseAttributeImportRQ> importAttributes,
      Map<String, Long> keyToAttributeId) {

    // Attribute IDs were already resolved/validated in bulk for this project in importFromFile,
    // so attach them directly instead of re-fetching each one via createTestCaseAttributes.
    var attributeIds = importAttributes.stream()
        .map(TmsTestCaseAttributeImportRQ::getKey)
        .map(keyToAttributeId::get)
        .filter(Objects::nonNull)
        .toList();

    if (!attributeIds.isEmpty()) {
      tmsTestCaseAttributeService.createTestCaseAttributesByIds(testCase, attributeIds);
    }
  }

  /**
   * Resolves base folder ID from API parameters for import.
   */
  private Long resolveBaseFolderIdForImport(long projectId, Long testFolderId,
      String testFolderName) {
    if (testFolderId != null) {
      // Validate folder exists
      if (!tmsTestFolderService.existsById(projectId, testFolderId)) {
        throw new ReportPortalException(NOT_FOUND,
            TEST_FOLDER_NOT_FOUND_BY_ID.formatted(testFolderId, projectId));
      }
      return testFolderId;
    }

    if (StringUtils.isNotBlank(testFolderName)) {
      // Create new folder at root level
      return tmsTestFolderService.resolveFolderPath(projectId, null, List.of(testFolderName));
    }

    // No folder specified - will use path from CSV or return null
    return null;
  }

  @Override
  @Transactional(readOnly = true)
  public void exportToFile(Long projectId, List<Long> testCaseIds, String format,
      boolean includeAttachments, HttpServletResponse response) {
    var exporter = exporterFactory.getExporter(format);

    List<Long> idsToExport;
    boolean includeLastExecution;
    if (testCaseIds != null && !testCaseIds.isEmpty()) {
      validateTestCasesExist(projectId, testCaseIds);
      idsToExport = testCaseIds;
      includeLastExecution = true;
    } else {
      idsToExport = tmsTestCaseRepository.findIdsByProjectId(projectId);
      includeLastExecution = false;
    }

    // Loaded and written in chunks (3 queries per chunk); the persistence context is cleared after
    // each chunk, so memory stays bounded by the chunk size
    var testCases = Lists.partition(idsToExport, EXPORT_CHUNK_SIZE)
        .stream()
        .flatMap(chunk -> loadExportChunk(projectId, chunk, includeLastExecution).stream());
    try {
      exporter.export(testCases, includeAttachments, response);
    } catch (RuntimeException e) {
      // Rows are streamed while chunks are still loading, so the response may already be
      // committed: the status cannot change to an error. Rethrow instead of ending the output
      // cleanly so that the connection is aborted and the client sees a failed download rather
      // than a truncated file.
      if (e.getCause() instanceof IOException) {
        // The client went away mid-download (Jackson wraps stream IOExceptions): not a server error
        log.debug("Test case export for project {} (format {}) interrupted: {}", projectId, format,
            e.getCause().toString());
      } else {
        log.error("Test case export failed for project {} ({} test cases, format {}), response "
            + "committed: {}", projectId, idsToExport.size(), format, response.isCommitted(), e);
      }
      throw e;
    }
  }

  private List<TmsTestCaseRS> loadExportChunk(long projectId, List<Long> chunk,
      boolean includeLastExecution) {
    var testCasesById = getByIdsMap(projectId, chunk, includeLastExecution);
    var testCases = chunk.stream()
        .map(testCasesById::get)
        .filter(Objects::nonNull)
        .toList();
    entityManager.clear();
    return testCases;
  }

  @Override
  @Transactional(readOnly = true)
  public Page<TmsTestCaseRS> getTestCasesByCriteria(long projectId, Filter filter,
      Pageable pageable) {
    var testCaseIds = tmsTestCaseFilterableRepository.findIdsByProjectIdAndFilter(
        projectId, filter, pageable
    );
    if (testCaseIds.hasContent()) {
      var testCaseDefaultVersions = tmsTestCaseVersionService.getDefaultVersions(
          testCaseIds.getContent());
      var testCases = tmsTestCaseRepository
          .findByProjectIdAndIds(projectId, testCaseIds.getContent())
          .stream()
          .collect(Collectors.toMap(TmsTestCase::getId, Function.identity()));

      var orderedTestTestCases = testCaseIds
          .getContent()
          .stream()
          .map(testCases::get)
          .filter(Objects::nonNull)
          .toList();

      var lastTestCasesExecutions = tmsTestCaseExecutionService.getLastTestCasesExecutionsByTestCaseIds(
          testCaseIds.getContent()
      );
      var metricsByVersionId = tmsTestCaseQualityService.buildMetricsBatch(testCaseDefaultVersions.values());

      var page = tmsTestCaseMapper.convert(
          orderedTestTestCases,
          testCaseDefaultVersions,
          lastTestCasesExecutions,
          metricsByVersionId,
          pageable,
          testCaseIds.getTotalElements()
      );
      withUnsentReviewComments(page.getContent());
      withAutomationState(projectId, page.getContent());
      withMadeReadyBy(page.getContent());

      return PagedResourcesAssembler
          .<TmsTestCaseRS>pageConverter()
          .apply(page);
    } else {
      return PagedResourcesAssembler
          .<TmsTestCaseRS>pageConverter()
          .apply(new PageImpl<>(Collections.emptyList(), pageable, 0));
    }
  }

  @Override
  @Transactional
  public void deleteAttributesFromTestCase(Long projectId, Long testCaseId,
      List<Long> attributeIds) {
    if (!tmsTestCaseRepository.existsByTestFolder_Project_IdAndId(projectId, testCaseId)) {
      throw new ReportPortalException(
          ErrorType.NOT_FOUND, TEST_CASE_NOT_FOUND_BY_ID.formatted(testCaseId, projectId)
      );
    }
    tmsTestCaseAttributeService.deleteByTestCaseIdAndAttributeIds(testCaseId,
        attributeIds);
  }

  @Override
  @Transactional
  public void patchTestCaseAttributes(Long projectId, BatchPatchTestCaseAttributesRQ patchRequest) {
    var testCaseIds = tmsTestCaseSelectionResolver.resolveForEdit(projectId, patchRequest);
    validateTestCasesExist(projectId, testCaseIds);

    var keysToRemove = Optional
        .ofNullable(patchRequest.getAttributeKeysToRemove())
        .orElse(Collections.emptySet());
    var keysToAdd = Optional
        .ofNullable(patchRequest.getAttributeKeysToAdd())
        .orElse(Collections.emptySet());

    var keysSetToRemove = new HashSet<>(keysToRemove);
    var keysSetToAdd = new HashSet<>(keysToAdd);

    var intersection = new HashSet<>(keysSetToRemove);
    intersection.retainAll(keysSetToAdd);

    keysSetToRemove.removeAll(intersection);
    keysSetToAdd.removeAll(intersection);

    if (!keysSetToRemove.isEmpty()) {
      var attributeIdsToRemove = tmsAttributeService.findExistingTagIdsByKeys(
          projectId, keysSetToRemove
      );
      if (!attributeIdsToRemove.isEmpty()) {
        tmsTestCaseAttributeService.deleteByTestCaseIdsAndAttributeIds(
            testCaseIds, attributeIdsToRemove
        );
      }
    }

    if (!keysSetToAdd.isEmpty()) {
      var attributeIdsToAdd = tmsAttributeService.resolveTagIdsByKeys(
          projectId, keysSetToAdd
      );
      if (!attributeIdsToAdd.isEmpty()) {
        tmsTestCaseAttributeService.addAttributesToTestCases(
            testCaseIds, attributeIdsToAdd
        );
      }
    }
  }

  @Override
  @Transactional(readOnly = true)
  public void validateTestCasesExist(Long projectId, List<Long> testCaseIds) {
    var existingTestCaseIds = new HashSet<>(
        tmsTestCaseRepository.findExistingIdsByProjectIdAndIds(projectId, testCaseIds)
    );

    var notFoundTestCaseIds = testCaseIds.stream()
        .filter(id -> !existingTestCaseIds.contains(id))
        .toList();

    if (!notFoundTestCaseIds.isEmpty()) {
      throw new ReportPortalException(
          NOT_FOUND,
          TEST_CASES_NOT_FOUND_BY_IDS.formatted(notFoundTestCaseIds, projectId)
      );
    }
  }

  @Override
  @Transactional
  public BatchDuplicateTestCasesRS duplicate(MembershipDetails membershipDetails,
      ReportPortalUser user,
      BatchDuplicateTestCasesRQ duplicateRequest) {
    var projectId = membershipDetails.getProjectId();
    var testCaseIds = tmsTestCaseSelectionResolver.resolveForDuplicate(projectId,
        duplicateRequest);
    validateTestCasesExist(projectId, testCaseIds);

    var targetFolderId = tmsTestFolderService.resolveTargetFolderId(
        projectId,
        duplicateRequest.getTestFolderId(),
        duplicateRequest.getTestFolder()
    );

    var duplicatedTestCases = testCaseIds
        .stream()
        .map(testCaseId -> duplicateTestCase(membershipDetails, user, projectId, testCaseId,
            targetFolderId))
        .toList();
    return BatchDuplicateTestCasesRS.builder()
        .testFolderId(targetFolderId)
        .testCases(duplicatedTestCases)
        .build();
  }

  @Override
  @Transactional
  public BatchTestCaseOperationResultRS duplicateTestCases(MembershipDetails membershipDetails,
      ReportPortalUser user, List<Long> testCaseIds) {
    return duplicateTestCases(membershipDetails, user, null, testCaseIds);
  }

  @Override
  @Transactional
  public BatchTestCaseOperationResultRS duplicateTestCases(MembershipDetails membershipDetails,
      ReportPortalUser user, TmsTestFolder targetFolder, List<Long> testCaseIds) {
    var successfulIds = new ArrayList<Long>();
    var projectId = membershipDetails.getProjectId();

    // All-or-nothing: a failure fails the whole request (and rolls back the transaction) instead
    // of reporting a partial success that cannot be committed
    for (var testCaseId : testCaseIds) {
      var duplicated = duplicateTestCaseInternal(membershipDetails, user, projectId,
          testCaseId, targetFolder);
      successfulIds.add(duplicated.testCase().getId());
    }

    return tmsTestCaseMapper.toBatchOperationResult(successfulIds, List.of());
  }

  private Long getTestFolderId(long projectId, Long testFolderId,
      NewTestFolderRQ testFolderRQ) {
    if (Objects.isNull(testFolderId) && Objects.isNull(testFolderRQ)) {
      return null;
    }
    if (nonNull(testFolderId)) {
      if (tmsTestFolderService.existsById(projectId, testFolderId)) {
        return testFolderId;
      } else {
        throw new ReportPortalException(
            NOT_FOUND, TEST_FOLDER_NOT_FOUND_BY_ID.formatted(testFolderId, projectId));
      }
    } else {
      return tmsTestFolderService
          .create(projectId, testFolderRQ)
          .getId();
    }
  }

  @Transactional
  public TmsTestCaseRS duplicateTestCase(MembershipDetails membershipDetails,
      ReportPortalUser user, long projectId, Long testCaseId, Long targetFolderId) {
    var targetFolder = targetFolderId != null
        ? tmsTestFolderService.getEntityById(projectId, targetFolderId)
        : null;
    var duplicated = duplicateTestCaseInternal(membershipDetails, user, projectId, testCaseId,
        targetFolder);
    return tmsTestCaseMapper.convert(duplicated.testCase(), duplicated.defaultVersion(),
        tmsTestCaseQualityService.buildMetrics(duplicated.defaultVersion()));
  }

  private record DuplicatedTestCase(TmsTestCase testCase, TmsTestCaseVersion defaultVersion) {

  }

  private DuplicatedTestCase duplicateTestCaseInternal(MembershipDetails membershipDetails,
      ReportPortalUser user, long projectId, Long testCaseId, TmsTestFolder targetFolder) {
    var originalTestCase = tmsTestCaseRepository
        .findByProjectIdAndId(projectId, testCaseId)
        .orElseThrow(() -> new ReportPortalException(
            NOT_FOUND, TEST_CASE_NOT_FOUND_BY_ID.formatted(testCaseId, projectId))
        );

    var originalDefaultVersion = tmsTestCaseVersionService.getDefaultVersion(testCaseId);

    var folderToUse = targetFolder != null ? targetFolder : originalTestCase.getTestFolder();

    var duplicatedTestCase = tmsTestCaseMapper.duplicateTestCase(originalTestCase, folderToUse);

    duplicatedTestCase = tmsTestCaseRepository.save(duplicatedTestCase);

    var duplicatedDefaultVersion = tmsTestCaseVersionService.duplicateDefaultVersion(
        duplicatedTestCase, originalDefaultVersion);

    if (CollectionUtils.isNotEmpty(originalTestCase.getAttributes())) {
      tmsTestCaseAttributeService.duplicateTestCaseAttributes(originalTestCase, duplicatedTestCase);
    }

    publishTestCaseCreatedEvent(membershipDetails, user, duplicatedTestCase,
        duplicatedDefaultVersion);

    return new DuplicatedTestCase(duplicatedTestCase, duplicatedDefaultVersion);
  }

  private void publishTestCaseCreatedEvent(MembershipDetails membershipDetails,
      ReportPortalUser user, TmsTestCase testCase, TmsTestCaseVersion version) {
    if (membershipDetails != null && user != null) {
      var after = tmsTestCaseActivityResourceMapper.buildActivityResource(testCase, version);
      eventPublisher.publishEvent(
          tmsTestCaseActivityResourceMapper.buildTestCaseCreatedEvent(membershipDetails, user,
              after)
      );
    }
  }


  @Override
  @Transactional(readOnly = true)
  public boolean existsById(Long projectId, Long testCaseId) {
    return tmsTestCaseRepository.existsByIdAndProjectId(testCaseId, projectId);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Long> getExistingTestCaseIds(Long projectId, List<Long> testCaseIds) {
    if (testCaseIds == null || testCaseIds.isEmpty()) {
      return List.of();
    }
    return tmsTestCaseRepository.findExistingTestCaseIds(projectId, testCaseIds);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Long> getReadyTestCaseIds(Long projectId, List<Long> testCaseIds) {
    if (testCaseIds == null || testCaseIds.isEmpty()) {
      return List.of();
    }
    return tmsTestCaseRepository.findIdsByProjectIdAndIdsAndStatus(projectId, testCaseIds, TmsTestCaseStatus.READY);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<TmsTestCaseInTestPlanRS> getTestCasesInTestPlan(Long projectId, Long testPlanId,
      Filter filter, Pageable pageable) {

    var enhancedFilter = enhanceFilterWithProjectIdAndTestPlanId(filter, projectId, testPlanId);

    var testCaseIdsPage = tmsTestCaseFilterableRepository.findIdsByFilter(enhancedFilter, pageable);

    if (testCaseIdsPage.isEmpty()) {
      return PagedResourcesAssembler
          .<TmsTestCaseInTestPlanRS>pageConverter()
          .apply(new PageImpl<>(Collections.emptyList(), pageable, 0));
    }

    var testCaseIds = testCaseIdsPage.getContent();

    // Fetch test cases
    var testCases = tmsTestCaseRepository
        .findByProjectIdAndIds(projectId, testCaseIds)
        .stream()
        .collect(Collectors.toMap(TmsTestCase::getId, Function.identity()));

    // Fetch default versions for test cases
    var defaultVersions = tmsTestCaseVersionService.getDefaultVersions(testCaseIds);

    // Fetch ONLY last executions for each test case within this test plan
    var lastExecutionsInTestPlan = tmsTestCaseExecutionService
        .findLastExecutionsByTestCaseIdsAndTestPlanId(testCaseIds, testPlanId);

    var launches = tmsManualLaunchService.getEntitiesByIds(
        projectId,
        lastExecutionsInTestPlan
            .values()
            .stream()
            .map(TmsTestCaseExecution::getLaunchId)
            .toList()
    );

    // Map to response DTOs maintaining order from pagination
    var orderedTestCaseResponses = testCaseIds
        .stream()
        .map(testCases::get)
        .filter(Objects::nonNull)
        .map(tc -> {
          var lastExecutionInTestPlan = lastExecutionsInTestPlan.get(tc.getId());

          return tmsTestCaseMapper.convertToTestCaseInTestPlanRS(
              tc,
              defaultVersions.get(tc.getId()),
              lastExecutionInTestPlan,
              nonNull(lastExecutionInTestPlan) ?
                  launches.get(lastExecutionInTestPlan.getLaunchId())
                  : null
          );
        })
        .toList();

    return PagedResourcesAssembler
        .<TmsTestCaseInTestPlanRS>pageConverter()
        .apply(new PageImpl<>(orderedTestCaseResponses, pageable,
            testCaseIdsPage.getTotalElements()));
  }

  @Override
  @Transactional(readOnly = true)
  public TmsTestCaseInTestPlanRS getTestCaseInTestPlan(Long projectId, Long testPlanId,
      Long testCaseId) {

    // Fetch a test case and verify it exists in a project
    var testCase = tmsTestCaseRepository.findByProjectIdAndId(projectId, testCaseId)
        .orElseThrow(() -> new ReportPortalException(
            NOT_FOUND, TEST_CASE_NOT_FOUND_BY_ID.formatted(testCaseId, projectId))
        );

    // Verify test case is added to the test plan
    verifyTestCaseInTestPlan(testPlanId, testCaseId, projectId);

    // Fetch default version
    var defaultVersion = tmsTestCaseVersionService.getDefaultVersion(testCaseId);

    // Fetch ALL executions for this test case within this test plan
    // They are ordered by test_item.start_time DESC, so first is the latest
    var allExecutionsInTestPlan = tmsTestCaseExecutionService
        .findByTestCaseIdAndTestPlanId(testCaseId, testPlanId);

    // Find the last execution (first in the list as they are ordered by start_time DESC)
    var lastExecution = CollectionUtils.isEmpty(allExecutionsInTestPlan) ?
        null : allExecutionsInTestPlan.getFirst();

    var launches = tmsManualLaunchService.getEntitiesByIds(
        projectId,
        allExecutionsInTestPlan
            .stream()
            .map(TmsTestCaseExecution::getLaunchId)
            .toList()
    );

    // Convert to response DTO with both last execution and all executions
    return tmsTestCaseMapper.convertToTestCaseInTestPlanRS(
        testCase,
        defaultVersion,
        lastExecution,
        allExecutionsInTestPlan,
        launches
    );
  }

  @Override
  @Transactional(readOnly = true)
  public TmsTestCase getEntityById(Long testCaseId) {
    log.debug("Getting test case entity by ID: {}", testCaseId);

    return tmsTestCaseRepository.findById(testCaseId)
        .orElseThrow(() -> new ReportPortalException(
            NOT_FOUND, "Test case with id: " + testCaseId + " not found")
        );
  }

  @Override
  @Transactional(readOnly = true)
  public List<TmsTestCaseRS> getByIds(long projectId, List<Long> testCaseIds) {
    return tmsTestCaseRepository
        .findByProjectIdAndIds(projectId, testCaseIds)
        .stream()
        .map(tmsTestCaseMapper::convert)
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public Map<Long, TmsTestCaseRS> getByIdsMap(long projectId, List<Long> testCaseIds,
      boolean includeLastExecution) {
    if (CollectionUtils.isEmpty(testCaseIds)) {
      return Collections.emptyMap();
    }
    var testCases = tmsTestCaseRepository.findByProjectIdAndIds(projectId, testCaseIds);
    var defaultVersions = tmsTestCaseVersionService.getDefaultVersions(testCaseIds);
    var lastExecutions = includeLastExecution
        ? tmsTestCaseExecutionService.getLastTestCasesExecutionsByTestCaseIds(testCaseIds)
        : Collections.<Long, TmsTestCaseExecution>emptyMap();
    var metricsByVersionId = tmsTestCaseQualityService.buildMetricsBatch(defaultVersions.values());

    var responsesById = testCases.stream().collect(Collectors.toMap(
        TmsTestCase::getId,
        testCase -> toTestCaseResource(testCase, defaultVersions, lastExecutions, metricsByVersionId,
            includeLastExecution),
        (first, ignored) -> first
    ));
    withUnsentReviewComments(responsesById.values());
    withAutomationState(projectId, responsesById.values());
    withMadeReadyBy(responsesById.values());
    return responsesById;
  }

  @Override
  @Transactional(readOnly = true)
  public List<Long> getTestCaseIdsInTestPlan(long projectId, Long testPlanId) {
    return PageableUtils
        .loadAll(
            pageable -> tmsTestCaseRepository.findIdsByCriteria(
                projectId,
                null, // no search query
                null, // no folder filter
                testPlanId, // filter by test plan
                pageable
            )
        );
  }

  /**
   * Verifies that test case is added to the test plan.
   *
   * @param testPlanId the test plan ID
   * @param testCaseId the test case ID
   * @param projectId  the project ID (for error message)
   * @throws ReportPortalException if test case not found in test plan
   */
  private void verifyTestCaseInTestPlan(Long testPlanId, Long testCaseId, Long projectId) {
    var testCaseIdsInPlan = tmsTestPlanTestCaseRepository.findTestCaseIdsByTestPlanId(testPlanId);

    if (!testCaseIdsInPlan.contains(testCaseId)) {
      throw new ReportPortalException(
          NOT_FOUND,
          TEST_CASE_NOT_FOUND_IN_TEST_PLAN.formatted(testCaseId, projectId, testPlanId)
      );
    }
  }

  private Filter enhanceFilterWithProjectIdAndTestPlanId(Filter originalFilter,
      Long projectId,
      Long testPlanId) {
    // Project and test plan always come from the path (the plan is verified against the project):
    // caller-supplied projectId/testPlanId criteria are dropped
    var conditions = new ArrayList<>(originalFilter.getFilterConditions()
        .stream()
        .filter(condition -> !(condition instanceof FilterCondition fc
            && (CRITERIA_TMS_TEST_CASE_PROJECT_ID.equals(fc.getSearchCriteria())
            || CRITERIA_TMS_TEST_CASE_PLAN_ID.equals(fc.getSearchCriteria()))))
        .toList());

    conditions.add(new FilterCondition(
        Condition.EQUALS,
        false,
        String.valueOf(projectId),
        CRITERIA_TMS_TEST_CASE_PROJECT_ID
    ));
    conditions.add(new FilterCondition(
        Condition.EQUALS,
        false,
        String.valueOf(testPlanId),
        CRITERIA_TMS_TEST_CASE_PLAN_ID
    ));

    return new Filter(TmsTestCase.class, conditions);
  }

  private TmsTestCaseRS toTestCaseResource(
      TmsTestCase testCase,
      Map<Long, TmsTestCaseVersion> defaultVersions,
      Map<Long, TmsTestCaseExecution> lastExecutions,
      Map<Long, TmsTestCaseMetricsRS> metricsByVersionId,
      boolean includeLastExecution) {
    var defaultVersion = defaultVersions.get(testCase.getId());
    var metrics = defaultVersion == null ? null : metricsByVersionId.get(defaultVersion.getId());
    return includeLastExecution
        ? tmsTestCaseMapper.convert(testCase, defaultVersion, lastExecutions.get(testCase.getId()), metrics)
        : tmsTestCaseMapper.convert(testCase, defaultVersion, metrics);
  }

  private void publishLifecycleChanged(Collection<Long> testCaseIds) {
    eventPublisher.publishEvent(new TmsTestCasesLifecycleChangedEvent(testCaseIds));
  }
}
