package com.epam.reportportal.base.infrastructure.persistence.dao.tms;

import com.epam.reportportal.base.infrastructure.persistence.dao.ReportPortalRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestFolder;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestFolderIdWithCountOfTestCases;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestFolderWithCountOfTestCases;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Repository interface for managing TMS test folders.
 *
 * <p>This repository provides methods for CRUD operations on test folders, including hierarchical
 * operations for managing folder structures, counting test cases, and handling subfolder
 * relationships within the Test Management System.
 * </p>
 *
 * @author Andrei_Varabyeu
 */
@Repository
public interface TmsTestFolderRepository extends ReportPortalRepository<TmsTestFolder, Long> {

  /**
   * Finds all test folders for a given project with their test case counts.
   *
   * <p>This method returns a paginated list of test folders along with the count of test cases
   * contained in each folder. The count includes only direct test cases, not those in subfolders.
   * </p>
   *
   * @param projectId the ID of the project to search folders in
   * @param pageable  pagination information
   * @return a page of test folders with their test case counts
   */
  @Query(
      "SELECT new com.epam.reportportal.base.infrastructure.persistence.entity.tms."
          + "TmsTestFolderWithCountOfTestCases(tf, COUNT(tc))"
          + "FROM TmsTestFolder tf "
          + "LEFT JOIN tf.testCases tc "
          + "WHERE tf.project.id = :projectId "
          + "GROUP BY tf.id"
  )
  Page<TmsTestFolderWithCountOfTestCases> findAllByProjectIdWithCountOfTestCases(
      @Param("projectId") long projectId, Pageable pageable
  );

  /**
   * Finds all test folders for a given project with their test case counts.
   *
   * <p>This method returns a paginated list of test folders along with the count of test cases
   * contained in each folder. The count includes only direct test cases, not those in subfolders.
   * </p>
   *
   * @param projectId the ID of the project to search folders in
   * @param pageable  pagination information
   * @return a page of test folders with their test case counts
   */
  @Query(
      "SELECT new com.epam.reportportal.base.infrastructure.persistence.entity.tms." +
          "TmsTestFolderWithCountOfTestCases(tf, COUNT(DISTINCT tc.id)) " +
          "FROM TmsTestFolder tf " +
          "JOIN tf.testCases tc " +
          "JOIN tc.testPlans tp " +
          "WHERE tf.project.id = :projectId AND tp.id = :testPlanId " +
          "GROUP BY tf.id"
  )
  Page<TmsTestFolderWithCountOfTestCases> findAllByProjectIdAndTestPlanIdWithCountOfTestCases(
      @Param("projectId") long projectId,
      @Param("testPlanId") Long testPlanId,
      Pageable pageable
  );

  /**
   * Finds test folders by their IDs and eagerly fetches their subfolders.
   *
   * <p>This method is useful when you need to work with folder hierarchies and want to avoid
   * N+1 query problems by fetching subfolders in a single query.
   * </p>
   *
   * @param folderIds list of folder IDs to retrieve
   * @return list of test folders with their subfolders loaded
   */
  @Query("SELECT tf FROM TmsTestFolder tf LEFT JOIN FETCH tf.subFolders WHERE tf.id IN :folderIds")
  List<TmsTestFolder> findByIdsWithSubFolders(@Param("folderIds") List<Long> folderIds);

  /**
   * Finds all direct subfolders of a given test folder with their test case counts.
   *
   * <p>This method returns only immediate children of the specified parent folder, not nested
   * subfolders at deeper levels. Each folder is returned with its direct test case count.
   * </p>
   *
   * @param projectId      the ID of the project
   * @param parentFolderId the ID of the parent folder
   * @param pageable       pagination information
   * @return a page of direct subfolders with their test case counts
   */
  @Query(
      "SELECT new com.epam.reportportal.base.infrastructure.persistence.entity.tms."
          + "TmsTestFolderWithCountOfTestCases(tf, COUNT(tc))"
          + "FROM TmsTestFolder tf "
          + "LEFT JOIN tf.testCases tc "
          + "WHERE tf.project.id = :projectId and tf.parentTestFolder.id = :parentFolderId "
          + "GROUP BY tf.id"
  )
  Page<TmsTestFolderWithCountOfTestCases> findAllByParentTestFolderIdWithCountOfTestCases(
      @Param("projectId") long projectId,
      @Param("parentFolderId") Long parentFolderId,
      Pageable pageable
  );

  /**
   * Finds a specific test folder by ID and project ID with its test case count.
   *
   * <p>This method returns a single folder with the count of test cases it directly contains.
   * The count does not include test cases from subfolders.
   * </p>
   *
   * @param projectId the ID of the project
   * @param folderId  the ID of the folder to find
   * @return an optional containing the folder with test case count, or empty if not found
   */
  @Query(
      "SELECT new com.epam.reportportal.base.infrastructure.persistence.entity.tms."
          + "TmsTestFolderWithCountOfTestCases(tf, COUNT(tc))"
          + "FROM TmsTestFolder tf "
          + "LEFT JOIN tf.testCases tc "
          + "WHERE tf.project.id = :projectId and tf.id = :folderId "
          + "GROUP BY tf.id"
  )
  Optional<TmsTestFolderWithCountOfTestCases> findByIdWithCountOfTestCases(
      @Param("projectId") Long projectId, @Param("folderId") Long folderId);

  /**
   * Returns test folder IDs and their corresponding test case counts.
   *
   * <p>This method is optimized for bulk operations where you only need folder IDs and their
   * test case counts without loading the full folder entities.
   * </p>
   *
   * @param projectId project id
   * @param folderIds list of folder IDs to get counts for
   * @return list of objects containing folder IDs and their test case counts
   */
  @Query("SELECT new com.epam.reportportal.base.infrastructure.persistence.entity.tms."
      + "TmsTestFolderIdWithCountOfTestCases(tf.id, COUNT(tc)) "
      + "FROM TmsTestFolder tf "
      + "LEFT JOIN tf.testCases tc "
      + "WHERE tf.id IN :folderIds "
      + "AND tf.project.id = :projectId "
      + "GROUP BY tf.id")
  List<TmsTestFolderIdWithCountOfTestCases> findTestCaseCountsByFolderIds(
      @Param("projectId") Long projectId, @Param("folderIds") List<Long> folderIds);

  /**
   * Finds a test folder by ID and eagerly fetches its subfolders.
   *
   * <p>This method is useful when you need to work with a specific folder and its immediate
   * subfolders without triggering additional queries.
   * </p>
   *
   * @param projectId project id
   * @param folderId  the ID of the folder to find
   * @return an optional containing the folder with subfolders loaded, or empty if not found
   */
  @Query("SELECT tf FROM TmsTestFolder "
      + "tf LEFT JOIN FETCH tf.subFolders "
      + "WHERE tf.id = :folderId and tf.project.id = :projectId"
  )
  Optional<TmsTestFolder> findByIdWithSubFolders(
      @Param("projectId") Long projectId,
      @Param("folderId") Long folderId
  );

  /**
   * Finds a folder by given ID and project ID.
   *
   * <p>This method ensures that the folder belongs to the specified project, providing an
   * additional security layer to prevent cross-project data access.
   * </p>
   *
   * @param id        ID of the folder to find
   * @param projectId ID of the project the folder should belong to
   * @return an optional containing the test folder, or empty if not found
   */
  Optional<TmsTestFolder> findByIdAndProjectId(long id, long projectId);

  /**
   * Recursively deletes a test folder and all its subfolders.
   *
   * <p>This method uses a recursive Common Table Expression (CTE) to identify all subfolders
   * at any level of nesting and then deletes them. The deletion is performed in a way that respects
   * the folder hierarchy.
   * </p>
   *
   * <p><strong>Warning:</strong> This method should be used after deleting all related entities
   * (test cases, attributes, etc.) to avoid foreign key constraint violations.
   * </p>
   *
   * <p><strong>Note:</strong> This query is PostgreSQL specific and may not work with other
   * database systems.
   * </p>
   *
   * @param projectId the project ID to ensure folder belongs to the correct project
   * @param folderId  the ID of the folder to delete (along with all its subfolders)
   */
  @Modifying
  @Query(value = "DELETE FROM tms_test_folder "
      + "WHERE id IN ("
      + "  WITH RECURSIVE folder_hierarchy AS ("
      + "    SELECT tf.id FROM tms_test_folder tf "
      + "    JOIN project p ON tf.project_id = p.id "
      + "    WHERE tf.id = :folderId AND p.id = :projectId "
      + "    UNION "
      + "    SELECT tf.id FROM tms_test_folder tf "
      + "    JOIN folder_hierarchy fh ON tf.parent_id = fh.id "
      + "    WHERE tf.project_id = :projectId "
      + "  ) "
      + "  SELECT id FROM folder_hierarchy"
      + ") ",
      nativeQuery = true)
  void deleteTestFolderWithSubfoldersById(@Param("projectId") Long projectId,
      @Param("folderId") Long folderId);

  /**
   * Returns those of the given folder IDs that exist in the project.
   *
   * @param projectId the project ID
   * @param ids       folder IDs to check
   * @return IDs of the folders that belong to the project
   */
  @Query("SELECT tf.id FROM TmsTestFolder tf WHERE tf.project.id = :projectId AND tf.id IN :ids")
  List<Long> findExistingIdsByProjectIdAndIdIn(@Param("projectId") Long projectId,
      @Param("ids") Collection<Long> ids);

  /**
   * Finds all folder IDs in the hierarchy starting from a given folder.
   *
   * <p>This method uses a recursive CTE to traverse the folder hierarchy and return all folder
   * IDs including the root folder and all its nested subfolders at any level.
   * </p>
   *
   * Note: This query is PostgreSQL specific and may not work with other
   * database systems.
   *
   * @param projectId the ID of the project to ensure security boundaries
   * @param folderId  the ID of the root folder to start the hierarchy traversal from
   * @return list of all folder IDs in the hierarchy (including the root folder)
   */
  @Query(value =
      "WITH RECURSIVE ids AS ("
          + "  SELECT id FROM tms_test_folder WHERE id = :folderId AND project_id = :projectId "
          + "  UNION "
          + "  SELECT tf.id FROM tms_test_folder tf JOIN ids ON tf.parent_id = ids.id"
          + "  WHERE tf.project_id = :projectId"
          + ") "
          + "SELECT id FROM ids",
      nativeQuery = true)
  List<Long> findAllFolderIdsInHierarchy(@Param("projectId") Long projectId,
      @Param("folderId") Long folderId);

  /**
   * Finds all ancestor folder IDs in the hierarchy starting from a given list of folders.
   *
   * <p>This method uses a recursive CTE to traverse the folder hierarchy upwards and return all
   * ancestor folder IDs including the initial folders and all their parents at any level.
   * </p>
   *
   * Note: This query is PostgreSQL specific and may not work with other
   * database systems.
   *
   * @param projectId the ID of the project to ensure security boundaries
   * @param folderIds the list of folder IDs to start the hierarchy traversal upwards from
   * @return list of all ancestor folder IDs in the hierarchy
   */
  @Query(value = """
      WITH RECURSIVE ids(id) AS (
        SELECT id FROM tms_test_folder WHERE id IN :folderIds AND project_id = :projectId
        UNION
        SELECT tf.parent_id FROM tms_test_folder tf JOIN ids ON tf.id = ids.id WHERE tf.parent_id IS NOT NULL
      )
      SELECT id FROM ids
      """, nativeQuery = true)
  List<Long> findAllParentFolderIds(@Param("projectId") Long projectId,
      @Param("folderIds") List<Long> folderIds);

  /**
   * This method determines whether a test folder with an id exists in a project.
   *
   * @param projectId project's id
   * @param id test folder's id
   * @return true if exists, false if not
   */
  Boolean existsByIdAndProjectId(long id, long projectId);

  /**
   * Checks if a folder with the given name exists in the specified parent folder.
   *
   * @param projectId      The ID of the project
   * @param name           The name of the folder
   * @param parentFolderId The ID of the parent folder (null for root level)
   * @return true if a folder with the name exists, false otherwise
   */
  @Query("""
      SELECT CASE WHEN COUNT(f) > 0 THEN true ELSE false END
      FROM TmsTestFolder f
      WHERE f.project.id = :projectId
      AND f.name = :name
      AND (:parentFolderId IS NULL AND f.parentTestFolder IS NULL 
           OR f.parentTestFolder.id = :parentFolderId)
      """)
  boolean existsByNameAndTestFolder(
      @Param("projectId") Long projectId,
      @Param("name") String name,
      @Param("parentFolderId") Long parentFolderId
  );

  /**
   * Counts the number of test cases in a folder.
   *
   * @param folderId The ID of the folder
   * @return The count of test cases
   */
  @Query("""
      SELECT COUNT(tc)
      FROM TmsTestCase tc
      WHERE tc.testFolder.id = :folderId
      """)
  Long countTestCasesByFolderId(@Param("folderId") Long folderId);

  /**
   * Finds all test case IDs in a specific folder, in the folder's custom order: by position, test
   * cases without a position last, then by ID.
   *
   * @param folderId The ID of the folder
   * @return List of test case IDs in custom order
   */
  @Query("""
      SELECT tc.id
      FROM TmsTestCase tc
      WHERE tc.testFolder.id = :folderId
      ORDER BY tc.position ASC NULLS LAST, tc.id ASC
      """)
  List<Long> findTestCaseIdsByFolderId(@Param("folderId") Long folderId);

  /**
   * Updates the folder for multiple test cases.
   *
   * @param testCaseIds The IDs of test cases to update
   * @param folderId    The ID of the new folder
   */
  @Modifying
  @Query("""
      UPDATE TmsTestCase tc
      SET tc.testFolder.id = :folderId
      WHERE tc.id IN :testCaseIds
      """)
  void updateTestCaseFolder(
      @Param("testCaseIds") List<Long> testCaseIds,
      @Param("folderId") Long folderId
  );

  /**
   * Finds unique test folders from test cases in a specific launch with test case counts.
   *
   * @param launchId launch ID
   * @param pageable pagination information
   * @return paginated list of unique folders with test case counts
   */
  @Query("""
    SELECT new com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestFolderWithCountOfTestCases(
        tc.testFolder, 
        COUNT(DISTINCT tc.id)
    )
    FROM TmsTestCaseExecution e
    JOIN TmsTestCase tc ON e.testCaseId = tc.id
    WHERE e.launchId = :launchId
    GROUP BY tc.testFolder.id, tc.testFolder.name, tc.testFolder.description, tc.testFolder.project.id, tc.testFolder.parentTestFolder.id
    ORDER BY tc.testFolder.name
    """)
  Page<TmsTestFolderWithCountOfTestCases> findUniqueFoldersByLaunchIdWithTestCaseCount(
      @Param("launchId") Long launchId,
      Pageable pageable
  );

  /**
   * Finds a folder by project ID, parent folder ID and name.
   * Used for resolving folder paths during import.
   *
   * @param projectId      the project ID
   * @param parentFolderId the parent folder ID (null for root level folders)
   * @param name           the folder name
   * @return optional containing the folder if found
   */
  @Query("""
      SELECT f FROM TmsTestFolder f
      WHERE f.project.id = :projectId
      AND f.name = :name
      AND (:parentFolderId IS NULL AND f.parentTestFolder IS NULL
           OR f.parentTestFolder.id = :parentFolderId)
      """)
  Optional<TmsTestFolder> findByProjectIdAndParentIdAndName(
      @Param("projectId") Long projectId,
      @Param("parentFolderId") Long parentFolderId,
      @Param("name") String name);

  /**
   * Finds the maximum index of test folders within a given parent folder.
   *
   * @param projectId project id
   * @param parentId  parent folder id (null for root folders)
   * @return the maximum index value, or null if no folders exist
   */
  @Query("SELECT MAX(tf.index) FROM TmsTestFolder tf WHERE tf.project.id = :projectId AND ((:parentId IS NULL AND tf.parentTestFolder IS NULL) OR tf.parentTestFolder.id = :parentId)")
  Integer findMaxIndex(@Param("projectId") Long projectId, @Param("parentId") Long parentId);

  /**
   * Shifts indexes of test folders starting from a given index by a specified amount.
   * This is typically used when inserting or deleting folders to maintain order.
   *
   * @param projectId project id
   * @param parentId  parent folder id (null for root folders)
   * @param fromIndex the index to start shifting from (inclusive)
   * @param amount    the amount to shift (positive to increment, negative to decrement)
   */
  @Modifying
  @Query("UPDATE TmsTestFolder tf SET tf.index = tf.index + :amount WHERE tf.project.id = :projectId AND ((:parentId IS NULL AND tf.parentTestFolder IS NULL) OR tf.parentTestFolder.id = :parentId) AND tf.index >= :fromIndex")
  void shiftIndexes(@Param("projectId") Long projectId, @Param("parentId") Long parentId,
      @Param("fromIndex") int fromIndex, @Param("amount") int amount);

  /**
   * Shifts indexes of test folders within a specific range by a specified amount.
   * This is useful for reordering operations where only a subset of items needs to be shifted.
   *
   * @param projectId project id
   * @param parentId  parent folder id (null for root folders)
   * @param start     the start index of the range (inclusive)
   * @param end       the end index of the range (inclusive)
   * @param amount    the amount to shift
   */
  @Modifying
  @Query("UPDATE TmsTestFolder tf "
      + "SET tf.index = tf.index + :amount "
      + "WHERE tf.project.id = :projectId "
      + "AND ((:parentId IS NULL AND tf.parentTestFolder IS NULL) OR tf.parentTestFolder.id = :parentId) "
      + "AND tf.index >= :start AND tf.index <= :end")
  void shiftIndexesBetween(
      @Param("projectId") Long projectId,
      @Param("parentId") Long parentId,
      @Param("start") int start,
      @Param("end") int end,
      @Param("amount") int amount
  );

  /**
   * Finds a test folder by its project ID and external ID.
   *
   * @param projectId  the project ID
   * @param externalId the external ID of the folder
   * @return an optional containing the test folder, or empty if not found
   */
  Optional<TmsTestFolder> findByProjectIdAndExternalId(Long projectId, String externalId);

  /**
   * Finds test folders by their project ID and a collection of external IDs.
   *
   * @param projectId   the project ID
   * @param externalIds the collection of external IDs
   * @return a list of test folders matching the criteria
   */
  List<TmsTestFolder> findByProjectIdAndExternalIdIn(Long projectId, Collection<String> externalIds);

  /**
   * Finds the (folder id, parent folder id) pairs of all test folders of a project. The parent id
   * is null for root folders.
   *
   * @param projectId the project ID
   * @return list of two-element arrays: folder id and parent folder id
   */
  @Query("SELECT tf.id, p.id FROM TmsTestFolder tf LEFT JOIN tf.parentTestFolder p "
      + "WHERE tf.project.id = :projectId")
  List<Object[]> findFolderIdAndParentIdByProjectId(@Param("projectId") Long projectId);

  /**
   * Acquires a transaction-scoped PostgreSQL advisory lock on the folder tree of a project. Used to
   * serialize folder syncs of one project, so a cycle check sees the moves committed by the other.
   * The two-key form keeps it apart from the single-key locks taken on launch ids.
   *
   * @param projectId the project ID
   */
  @Query(value = "SELECT pg_advisory_xact_lock(hashtext('tms_folder_tree'), "
      + "CAST(:projectId % 2147483647 AS integer))", nativeQuery = true)
  void lockFolderTree(@Param("projectId") Long projectId);

}