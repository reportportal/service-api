package com.epam.reportportal.base.core.tms.service;

import com.epam.reportportal.base.core.tms.dto.TmsTestCaseGenerationRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseInTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDuplicateTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDuplicateTestCasesRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchPatchTestCaseAttributesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchPatchTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchPatchTestCasesRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchReorderTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationResultRS;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCase;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestFolder;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.Page;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

public interface TmsTestCaseService {

  List<TmsTestCaseRS> getTestCaseByProjectId(long projectId);

  TmsTestCaseRS getById(long projectId, Long testCaseId);

  /**
   * Same as {@link #getById(long, Long)}, but allows skipping the lookup of the test case's last
   * execution when the caller does not need it (e.g. when adding test cases to a launch).
   */
  default TmsTestCaseRS getById(long projectId, Long testCaseId, boolean includeLastExecution) {
    return getById(projectId, testCaseId);
  }

  TmsTestCaseRS create(
      MembershipDetails membershipDetails,
      ReportPortalUser user,
      TmsTestCaseRQ tmsTestCaseRQ
  );

  TmsTestCaseRS update(MembershipDetails membershipDetails,
      ReportPortalUser user, Long testCaseId, TmsTestCaseRQ tmsTestCaseRQ);

  TmsTestCaseRS patch(MembershipDetails membershipDetails,
      ReportPortalUser user, Long testCaseId, TmsTestCaseRQ tmsTestCaseRQ);

  /**
   * Records AI quality scores and/or generation cost for a test case's current default
   * version, in a dedicated call separate from editing its content
   * ({@link #create}/{@link #update}/{@link #patch}). This is the AI signal: submitting it
   * ratchets {@code origin MANUAL -> AI} (never back) and, the first time that happens,
   * defaults {@code status} to {@code DRAFT}.
   *
   * @param projectId  project the test case must belong to
   * @param testCaseId the test case to record scores/generation for
   * @param rq         quality scores (full replace) and/or generation metadata
   * @return the test case, reflecting the (possibly ratcheted) origin/status and new metrics
   */
  TmsTestCaseRS applyGeneration(Long projectId, Long testCaseId, @Valid TmsTestCaseGenerationRQ rq);

  void delete(MembershipDetails membershipDetails,
      ReportPortalUser user, Long testCaseId);

  void deleteByTestFolderId(MembershipDetails membershipDetails,
      ReportPortalUser user, long folderId);

  void delete(MembershipDetails membershipDetails,
      ReportPortalUser user, @Valid BatchDeleteTestCasesRQ deleteRequest);

  BatchPatchTestCasesRS patch(long projectId, @Valid BatchPatchTestCasesRQ patchRequest);

  /**
   * Moves test cases inside the custom order of a folder.
   *
   * @param projectId      the project ID
   * @param testFolderId   the folder the test cases are placed in directly
   * @param reorderRequest the test cases to move and the anchor test case
   */
  void reorder(long projectId, long testFolderId, @Valid BatchReorderTestCasesRQ reorderRequest);

  List<TmsTestFolderRS> importFromFile(
      MembershipDetails membershipDetails,
      ReportPortalUser user,
      Long testFolderId,
      String testFolderName,
      MultipartFile file
  );

  void exportToFile(Long projectId, List<Long> ids, String format, boolean includeAttachments,
      HttpServletResponse response);

  Page<TmsTestCaseRS> getTestCasesByCriteria(long projectId, Filter filter, Pageable pageable);

  /**
   * Deletes specific attributes from a test case.
   *
   * @param projectId    The project ID.
   * @param testCaseId   The test case ID.
   * @param attributeIds List of attribute IDs to delete.
   */
  void deleteAttributesFromTestCase(Long projectId, Long testCaseId, List<Long> attributeIds);

  /**
   * Patch specific attributes from multiple test cases.
   *
   * @param projectId    The project ID.
   * @param patchRequest Patch request.
   */
  void patchTestCaseAttributes(Long projectId, BatchPatchTestCaseAttributesRQ patchRequest);

  @Transactional(readOnly = true)
  boolean existsById(Long projectId, Long testCaseId);

  @Transactional(readOnly = true)
  List<Long> getExistingTestCaseIds(Long projectId, List<Long> testCaseIds);

  /**
   * Ids among {@code testCaseIds} that exist in the project and are {@code READY}.
   */
  @Transactional(readOnly = true)
  List<Long> getReadyTestCaseIds(Long projectId, List<Long> testCaseIds);

  /**
   * Verifies if test cases exist by provided ids in the project
   *
   * @param projectId   project id associated with a test cases
   * @param testCaseIds target test case ids to be existed
   */
  void validateTestCasesExist(Long projectId, @NotEmpty List<Long> testCaseIds);

  /**
   * Server-computed status assignment for Pipeline Auto-Ready — not exposed via any
   * client-facing endpoint. Promote-only: sets {@code READY} on an AI-origin {@code DRAFT} test
   * case whose current default-version quality score meets {@code threshold}. Never demotes, and
   * never touches manual or already-Ready cases. No-op if the test case doesn't exist, or has no
   * usable score yet (never scored, or scored but obsolete since the scenario changed) —
   * Auto-Ready only ever acts on a score that reflects current content.
   *
   * @param projectId  project the test case must belong to
   * @param testCaseId the test case to (re-)evaluate
   * @param threshold  the pipeline's {@code autoReadyThreshold} (0-100)
   * @return whether this call made the test case Ready
   */
  boolean applyAutoReady(Long projectId, Long testCaseId, int threshold);

  /**
   * Batched form of {@link #applyAutoReady(Long, Long, int)} — takes the already-loaded entities
   * (no per-id re-fetch) and evaluates/saves all of them via the existing batch helpers
   * ({@code TmsTestCaseVersionService.getDefaultVersions}, {@code TmsTestCaseQualityService.buildMetricsBatch})
   * instead of one round-trip per test case.
   *
   * @param projectId  project the test cases must belong to
   * @param testCases  already-loaded test case entities to (re-)evaluate
   * @param threshold  the pipeline's {@code autoReadyThreshold} (0-100)
   * @return how many test cases were promoted to {@code READY}
   */
  int applyAutoReadyBatch(Long projectId, Collection<TmsTestCase> testCases, int threshold);

  /**
   * Bulk lookup of test case entities by their {@code displayId} within a project — used by
   * callers (e.g. Pipeline ingest) that need the entities themselves, not the response DTO, so
   * they don't have to depend on the repository directly.
   *
   * @param projectId  project the test cases must belong to
   * @param displayIds display ids to resolve
   * @return the test cases found (unresolvable display ids are silently omitted)
   */
  List<TmsTestCase> getEntitiesByDisplayIds(Long projectId, Collection<String> displayIds);

  /**
   * Duplicates multiple test cases with all their related data.
   *
   * @param membershipDetails The membership details.
   * @param user The report portal user.
   * @param duplicateRequest Request containing test case IDs to duplicate.
   * @return A list of data transfer objects containing details of the duplicated test cases.
   */
  BatchDuplicateTestCasesRS duplicate(MembershipDetails membershipDetails, ReportPortalUser user,
      BatchDuplicateTestCasesRQ duplicateRequest);

  BatchTestCaseOperationResultRS duplicateTestCases(MembershipDetails membershipDetails, ReportPortalUser user,
      List<Long> originalTestCaseIds);

  BatchTestCaseOperationResultRS duplicateTestCases(MembershipDetails membershipDetails, ReportPortalUser user,
      TmsTestFolder targetFolder, List<Long> originalTestCaseIds);

  /**
   * Retrieves test cases added to a test plan with pagination. Returns test cases with last execution only (without
   * full execution history).
   *
   * @param projectId  the project ID
   * @param testPlanId the test plan ID
   * @param filter     the filter parameters
   * @param pageable   pagination parameters
   * @return page of test cases added to the test plan
   */
  Page<TmsTestCaseInTestPlanRS> getTestCasesInTestPlan(Long projectId, Long testPlanId,
      Filter filter, Pageable pageable);

  /**
   * Retrieves a single test case in test plan with full execution history.
   *
   * @param projectId  the project ID
   * @param testPlanId the test plan ID
   * @param testCaseId the test case ID
   * @return test case with last execution and all executions
   */
  TmsTestCaseInTestPlanRS getTestCaseInTestPlan(Long projectId, Long testPlanId, Long testCaseId);

  /**
   * Gets test case entity by ID (for internal service usage).
   *
   * @param testCaseId test case ID
   * @return test case entity
   * @throws ReportPortalException if test case not found
   */
  TmsTestCase getEntityById(Long testCaseId);

  List<TmsTestCaseRS> getByIds(long projectId, List<Long> testCaseIds);

  /**
   * Batch variant of {@link #getById(long, Long)} that fetches multiple test cases in a single
   * round-trip, keyed by test case id. Includes last execution details for each test case.
   */
  default Map<Long, TmsTestCaseRS> getByIdsMap(long projectId, List<Long> testCaseIds) {
    return getByIdsMap(projectId, testCaseIds, true);
  }

  /**
   * Same as {@link #getByIdsMap(long, List)}, but allows skipping the lookup of each test case's
   * last execution when the caller does not need it (e.g. when adding test cases to a launch).
   */
  default Map<Long, TmsTestCaseRS> getByIdsMap(long projectId, List<Long> testCaseIds, boolean includeLastExecution) {
    return Map.of();
  }

  List<Long> getTestCaseIdsInTestPlan(long projectId, Long testPlanId);
}
