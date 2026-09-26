package com.epam.reportportal.base.infrastructure.persistence.dao.tms;

import com.epam.reportportal.base.infrastructure.persistence.entity.tms.enums.TmsTestCaseStatus;
import com.epam.reportportal.base.infrastructure.persistence.dao.ReportPortalRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCase;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface TmsTestCaseRepository extends ReportPortalRepository<TmsTestCase, Long> {

  @Query("SELECT tc FROM TmsTestCase tc " +
      "LEFT JOIN FETCH tc.attributes t " +
      "WHERE tc.project.id = :projectId"
  )
  List<TmsTestCase> findByProjectId(Long projectId);

  @Query("SELECT tc.id FROM TmsTestCase tc " +
      "WHERE tc.project.id = :projectId"
  )
  List<Long> findIdsByProjectId(Long projectId);

  @Query("SELECT tc FROM TmsTestCase tc " +
      "LEFT JOIN FETCH tc.attributes t " +
      "WHERE tc.project.id = :projectId AND tc.id = :id"
  )
  Optional<TmsTestCase> findByProjectIdAndId(@Param("projectId") Long projectId,
      @Param("id") Long id);

  Optional<TmsTestCase> findByProjectIdAndExternalId(Long projectId, String externalId);

  List<TmsTestCase> findByProjectIdAndExternalIdIn(Long projectId, Collection<String> externalIds);

  List<TmsTestCase> findByProjectIdAndDisplayIdIn(Long projectId, Collection<String> displayIds);

  @Query("SELECT DISTINCT tc FROM TmsTestCase tc " +
      "LEFT JOIN FETCH tc.attributes t " +
      "WHERE tc.project.id = :projectId AND tc.id IN (:ids)"
  )
  List<TmsTestCase> findByProjectIdAndIds(@Param("projectId") Long projectId,
      @Param("ids") List<Long> ids);

  @Query("SELECT tc.id FROM TmsTestCase tc "+
      "WHERE tc.project.id = :projectId AND tc.id IN (:ids)"
  )
  List<Long> findExistingIdsByProjectIdAndIds(@Param("projectId") Long projectId,
      @Param("ids") List<Long> ids);

  @Query("SELECT tc.id FROM TmsTestCase tc "
      + "WHERE tc.project.id = :projectId AND tc.id IN (:ids) AND tc.status = :status")
  List<Long> findIdsByProjectIdAndIdsAndStatus(@Param("projectId") Long projectId,
      @Param("ids") List<Long> ids, @Param("status") TmsTestCaseStatus status);

  Boolean existsByTestFolder_Project_IdAndId(@Param("projectId") Long projectId,
      @Param("id") Long id);

  /**
   * Finds test case ids by project with optional search and folder filtering, supporting
   * pagination.
   *
   * @param projectId    The project ID
   * @param search       Optional search term for full-text search in name and description
   * @param testFolderId Optional test folder ID to filter by specific folder
   * @param testPlanId   Optional test plan ID to filter by specific test plan
   * @param pageable     Pagination parameters
   * @return Page of test case ids matching the criteria
   */
  @Query(value = "SELECT tc.id FROM tms_test_case tc "
      + "JOIN tms_test_folder tf ON tf.id = tc.test_folder_id "
      + "LEFT JOIN tms_test_plan_test_case tptc ON tptc.test_case_id = tc.id "
      + "WHERE tc.project_id = :projectId "
      + "AND (:testFolderId IS NULL OR tf.id = :testFolderId) "
      + "AND (:search IS NULL OR tc.search_vector @@ plainto_tsquery('simple', :search)) "
      + "AND (:testPlanId IS NULL OR tptc.test_plan_id = :testPlanId)",
      countQuery = "SELECT COUNT(tc.id) FROM tms_test_case tc "
          + "JOIN tms_test_folder tf ON tf.id = tc.test_folder_id "
          + "LEFT JOIN tms_test_plan_test_case tptc ON tptc.test_case_id = tc.id "
          + "WHERE tf.project_id = :projectId "
          + "AND (:testFolderId IS NULL OR tf.id = :testFolderId) "
          + "AND (:search IS NULL OR tc.search_vector @@ plainto_tsquery('simple', :search)) "
          + "AND (:testPlanId IS NULL OR tptc.test_plan_id = :testPlanId)",
      nativeQuery = true)
  Page<Long> findIdsByCriteria(@Param("projectId") Long projectId,
      @Param("search") String search,
      @Param("testFolderId") Long testFolderId,
      @Param("testPlanId") Long testPlanId,
      Pageable pageable);

  /**
   * Deletes all test cases that belong to the specified folder or any of its subfolders. Uses a
   * recursive Common Table Expression (CTE) to identify all subfolders at any level of nesting and
   * then deletes test cases associated with those folders.
   *
   * @param projectId The project ID to ensure folder belongs to the correct project
   * @param folderId  The ID of the folder
   */
  @Modifying
  @Query(value = "DELETE FROM tms_test_case tc " +
      "WHERE tc.project_id = :projectId " +
      "AND tc.test_folder_id IN (" +
      "  WITH RECURSIVE folder_hierarchy AS (" +
      "    SELECT tf.id FROM tms_test_folder tf " +
      "    JOIN project p ON tf.project_id = p.id " +
      "    WHERE tf.id = :folderId AND p.id = :projectId " +
      "    UNION " +
      "    SELECT tf.id FROM tms_test_folder tf " +
      "    JOIN folder_hierarchy fh ON tf.parent_id = fh.id " +
      "    WHERE tf.project_id = :projectId " +
      "  ) " +
      "  SELECT id FROM folder_hierarchy" +
      ")",
      nativeQuery = true)
  void deleteTestCasesByFolderId(@Param("projectId") Long projectId,
      @Param("folderId") Long folderId);

  /**
   * Deletes multiple test cases by their IDs in a single batch operation.
   *
   * <p>This method performs a bulk delete operation which is more efficient than deleting test
   * cases one by one. If any of the provided IDs don't exist, they will be silently ignored without
   * throwing an exception.
   * </p>
   *
   * @param projectId   the project the test cases must belong to. Rows from other projects are not
   *                    deleted.
   * @param testCaseIds the list of test case IDs to delete. Cannot be null, but can be empty. If
   *                    empty list is provided, no deletion will be performed.
   */
  @Modifying
  @Query(value = "DELETE FROM TmsTestCase tc "
      + "WHERE tc.id IN (:testCaseIds) AND tc.project.id = :projectId")
  void deleteAllByTestCaseIds(@Param("projectId") Long projectId,
      @Param("testCaseIds") List<Long> testCaseIds);

  /**
   * Updates multiple test cases with new field values in a single batch operation.
   *
   * <p>This method performs a conditional update using CASE statements to only update fields when
   * new values are provided (not null). Currently supports updating the test folder ID, but is
   * designed to be extensible for additional fields in the future.
   * </p>
   * The update logic:
   * <ul>
   *   <li>If testFolderId is not null, updates the test_folder_id field</li>
   *   <li>If testFolderId is null, leaves the current test_folder_id unchanged</li>
   *   <li>Only test cases with IDs in the provided list will be updated</li>
   *   <li>Non-existent IDs will be silently ignored</li>
   * </ul>
   * <p>
   * <strong>Future extensibility:</strong> Additional fields can be added by uncommenting
   * and modifying the template CASE statements in the query.
   * </p>
   * @param projectId    the project the test cases must belong to. Rows from other projects are
   *                     not updated.
   *
   * @param testCaseIds  the list of test case IDs to update. Cannot be null, but can be empty. If
   *                     empty, no updates will be performed.
   * @param testFolderId the new test folder ID to assign. If null, the current test folder
   *                     assignment will remain unchanged.
   * @param priority     the new priority to assign
   * <p>A test case that moves to another folder loses its position here. The service then puts
   * it at the end of the target folder's custom order.</p>
   */
  @Modifying
  @Query(value = "UPDATE tms_test_case "
      + "SET position = CASE "
      + "    WHEN :testFolderId IS NOT NULL AND :testFolderId <> test_folder_id THEN NULL "
      + "    ELSE position "
      + "END, "
      + "test_folder_id = CASE "
      + "    WHEN :testFolderId IS NOT NULL THEN :testFolderId "
      + "    ELSE test_folder_id "
      + "END, "
      + "priority = CASE "
      + "    WHEN :priority IS NOT NULL THEN :priority "
      + "    ELSE priority "
      + "END "
      // here we can add another fields in the future:
      // + ", description = CASE "
      // + "    WHEN :description IS NOT NULL THEN :description "
      // + "    ELSE description "
      //       + "END "
      + "WHERE id IN (:testCaseIds) "
      + "AND project_id = :projectId",
      nativeQuery = true)
  void patch(
      @Param("projectId") Long projectId,
      @Param("testCaseIds") List<Long> testCaseIds,
      @Param("testFolderId") Long testFolderId,
      @Param("priority") String priority);

  /**
   * Checks if a test case exists by ID within the project
   *
   * @param testCaseId test case ID
   * @param projectId project ID
   * @return true if a test case exists in the project
   */
  @Query("SELECT COUNT(tc) > 0 FROM TmsTestCase tc " +
      "WHERE tc.id = :testCaseId " +
      "AND tc.project.id = :projectId")
  boolean existsByIdAndProjectId(@Param("testCaseId") Long testCaseId,
      @Param("projectId") Long projectId);

  /**
   * Returns list of test case IDs that exist in the project from the provided list
   *
   * @param projectId project ID
   * @param testCaseIds list of test case IDs to check
   * @return list of test case IDs that actually exist in the project
   */
  @Query("SELECT tc.id FROM TmsTestCase tc " +
      "WHERE tc.id IN :testCaseIds " +
      "AND tc.project.id = :projectId")
  List<Long> findExistingTestCaseIds(@Param("projectId") Long projectId,
      @Param("testCaseIds") List<Long> testCaseIds);

  /**
   * Finds all test case IDs that belong to the specified folder or any of its subfolders within the project.
   *
   * @param projectId    the project ID
   * @param testFolderId the root test folder ID
   * @return list of test case IDs within the folder hierarchy
   */
  @Query(value = "SELECT tc.id FROM tms_test_case tc "
      + "WHERE tc.project_id = :projectId "
      + "AND tc.test_folder_id IN ("
      + "  WITH RECURSIVE folder_hierarchy AS ("
      + "    SELECT tf.id FROM tms_test_folder tf "
      + "    JOIN project p ON tf.project_id = p.id "
      + "    WHERE tf.id = :testFolderId AND p.id = :projectId "
      + "    UNION "
      + "    SELECT tf.id FROM tms_test_folder tf "
      + "    JOIN folder_hierarchy fh ON tf.parent_id = fh.id "
      + "    WHERE tf.project_id = :projectId "
      + "  ) "
      + "  SELECT id FROM folder_hierarchy "
      + ")",
      nativeQuery = true)
  List<Long> findIdsByProjectIdAndTestFolderId(@Param("projectId") Long projectId,
      @Param("testFolderId") Long testFolderId);

  /**
   * Locks the folders until the end of the transaction, in ID order. Every change of a folder's
   * custom order takes this lock first, so changes of the same folder run one after another (also
   * appends to an empty folder), and moves between folders cannot deadlock. {@code FOR NO KEY
   * UPDATE} does not block creating test cases in the folder.
   *
   * @param projectId the project ID
   * @param folderIds the folders whose custom order changes
   * @return the locked folder IDs
   */
  @Query(value = "SELECT tf.id FROM tms_test_folder tf "
      + "WHERE tf.project_id = :projectId AND tf.id IN (:folderIds) "
      + "ORDER BY tf.id "
      + "FOR NO KEY UPDATE",
      nativeQuery = true)
  List<Long> lockTestFoldersForCustomOrder(@Param("projectId") Long projectId,
      @Param("folderIds") Collection<Long> folderIds);

  /**
   * Returns the current folder and position of the test cases.
   *
   * @param projectId   the project ID
   * @param testCaseIds the test case IDs
   * @return rows of {@code [id, test_folder_id, position]}
   */
  @Query(value = "SELECT tc.id, tc.test_folder_id, tc.position FROM tms_test_case tc "
      + "WHERE tc.project_id = :projectId AND tc.id IN (:testCaseIds)",
      nativeQuery = true)
  List<Object[]> findFolderAndPositionByProjectIdAndIds(@Param("projectId") Long projectId,
      @Param("testCaseIds") Collection<Long> testCaseIds);

  /**
   * Returns the folders that hold the test cases.
   *
   * @param projectId   the project ID
   * @param testCaseIds the test case IDs
   * @return distinct folder IDs
   */
  @Query(value = "SELECT DISTINCT tc.test_folder_id FROM tms_test_case tc "
      + "WHERE tc.project_id = :projectId AND tc.id IN (:testCaseIds)",
      nativeQuery = true)
  List<Long> findTestFolderIdsByProjectIdAndIds(@Param("projectId") Long projectId,
      @Param("testCaseIds") Collection<Long> testCaseIds);

  /**
   * Returns the IDs of the test cases placed directly in the folder, in custom order: by position,
   * test cases without a position last, then by ID. Locks the rows, so concurrent reorders of the
   * same folder run one after another.
   *
   * @param projectId    the project ID
   * @param testFolderId the folder ID (subfolders are not included)
   * @return ordered test case IDs
   */
  @Query(value = "SELECT tc.id FROM tms_test_case tc "
      + "WHERE tc.project_id = :projectId AND tc.test_folder_id = :testFolderId "
      + "ORDER BY tc.position ASC NULLS LAST, tc.id ASC "
      + "FOR UPDATE",
      nativeQuery = true)
  List<Long> findIdsInCustomOrderForUpdate(@Param("projectId") Long projectId,
      @Param("testFolderId") Long testFolderId);

  /**
   * Writes the custom order of a folder: the test case at index {@code i} of {@code orderedIds}
   * gets position {@code i + 1}. Does not change {@code updated_at}.
   *
   * @param projectId    the project ID
   * @param testFolderId the folder ID
   * @param orderedIds   all test case IDs of the folder in the new order
   */
  default void updatePositions(Long projectId, Long testFolderId, List<Long> orderedIds) {
    updatePositions(projectId, testFolderId,
        orderedIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
  }

  /**
   * See {@link #updatePositions(Long, Long, List)}; {@code orderedIds} is a comma-separated list.
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(value = "UPDATE tms_test_case tc "
      + "SET position = o.ord "
      + "FROM unnest(CAST(string_to_array(:orderedIds, ',') AS BIGINT[])) "
      + "WITH ORDINALITY AS o(id, ord) "
      + "WHERE tc.id = o.id AND tc.project_id = :projectId AND tc.test_folder_id = :testFolderId",
      nativeQuery = true)
  void updatePositions(@Param("projectId") Long projectId,
      @Param("testFolderId") Long testFolderId,
      @Param("orderedIds") String orderedIds);

  /**
   * Counts the test cases that belong to the specified folders or any of their subfolders within the
   * project.
   *
   * @param projectId the project ID
   * @param folderIds the root test folder IDs
   * @return number of test cases within the folder hierarchies
   */
  @Query(value = "WITH RECURSIVE folder_hierarchy AS ("
      + "  SELECT tf.id FROM tms_test_folder tf "
      + "  WHERE tf.id IN (:folderIds) AND tf.project_id = :projectId "
      + "  UNION "
      + "  SELECT tf.id FROM tms_test_folder tf "
      + "  JOIN folder_hierarchy fh ON tf.parent_id = fh.id "
      + "  WHERE tf.project_id = :projectId "
      + ") "
      + "SELECT COUNT(*) FROM tms_test_case tc "
      + "WHERE tc.project_id = :projectId "
      + "AND tc.test_folder_id IN (SELECT id FROM folder_hierarchy)",
      nativeQuery = true)
  long countByProjectIdAndTestFolderIds(@Param("projectId") Long projectId,
      @Param("folderIds") Collection<Long> folderIds);

  /**
   * Finds all test case IDs that belong to the specified folders or any of their subfolders within
   * the project, ordered by ID.
   *
   * @param projectId the project ID
   * @param folderIds the root test folder IDs
   * @return distinct test case IDs within the folder hierarchies
   */
  @Query(value = "WITH RECURSIVE folder_hierarchy AS ("
      + "  SELECT tf.id FROM tms_test_folder tf "
      + "  WHERE tf.id IN (:folderIds) AND tf.project_id = :projectId "
      + "  UNION "
      + "  SELECT tf.id FROM tms_test_folder tf "
      + "  JOIN folder_hierarchy fh ON tf.parent_id = fh.id "
      + "  WHERE tf.project_id = :projectId "
      + ") "
      + "SELECT tc.id FROM tms_test_case tc "
      + "WHERE tc.project_id = :projectId "
      + "AND tc.test_folder_id IN (SELECT id FROM folder_hierarchy) "
      + "ORDER BY tc.id",
      nativeQuery = true)
  List<Long> findIdsByProjectIdAndTestFolderIds(@Param("projectId") Long projectId,
      @Param("folderIds") Collection<Long> folderIds);
}
