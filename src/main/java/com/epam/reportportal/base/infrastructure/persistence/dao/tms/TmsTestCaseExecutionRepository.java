package com.epam.reportportal.base.infrastructure.persistence.dao.tms;

import com.epam.reportportal.base.infrastructure.persistence.dao.ReportPortalRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseExecution;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.projection.TmsTestCaseExecutionStatusCount;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.projection.TmsTestCaseExecutionStatusCountByLaunch;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.projection.TmsTestCasePriorityCount;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Repository for {@link TmsTestCaseExecution} entity.
 */
public interface TmsTestCaseExecutionRepository extends
    ReportPortalRepository<TmsTestCaseExecution, Long> {

  /**
   * Locks the execution row until the end of the transaction, to serialize writers that read the comment and then
   * rewrite it.
   *
   * @param executionId the execution ID
   * @return the ID if the execution exists, empty otherwise
   */
  @Query(value = "SELECT id FROM tms_test_case_execution WHERE id = :executionId FOR UPDATE",
      nativeQuery = true)
  Optional<Long> lockById(@Param("executionId") Long executionId);

  @Query("""
      SELECT e
      FROM TmsTestCaseExecution e
      JOIN TestItem ti ON ti.itemId = e.testItem.itemId
      JOIN Launch l ON l.id = ti.launchId
      JOIN TmsTestPlan tp ON tp.id = l.testPlanId
      WHERE e.testCaseId IN :testCaseIds
        AND tp.id = :testPlanId
      ORDER BY ti.startTime DESC
      """)
  List<TmsTestCaseExecution> findByTestCaseIdsAndTestPlanId(
      @Param("testCaseIds") List<Long> testCaseIds,
      @Param("testPlanId") Long testPlanId
  );

  @Query("""
      SELECT e
      FROM TmsTestCaseExecution e
      JOIN TestItem ti ON ti.itemId = e.testItem.itemId
      JOIN Launch l ON l.id = ti.launchId
      WHERE e.testCaseId IN :testCaseIds
      ORDER BY ti.startTime DESC
      """)
  List<TmsTestCaseExecution> findByTestCaseIds(
      @Param("testCaseIds") List<Long> testCaseIds
  );

  @Query("""
      SELECT e
      FROM TmsTestCaseExecution e
      JOIN TestItem ti ON ti.itemId = e.testItem.itemId
      JOIN Launch l ON l.id = ti.launchId
      JOIN TmsTestPlan tp ON tp.id = l.testPlanId
      WHERE e.testCaseId = :testCaseId
            AND tp.id = :testPlanId
      ORDER BY ti.startTime DESC
      """)
  List<TmsTestCaseExecution> findByTestCaseIdAndTestPlanId(
      @Param("testCaseId") Long testCaseId,
      @Param("testPlanId") Long testPlanId
  );

  @Query("""
      SELECT e
      FROM TmsTestCaseExecution e
      JOIN TestItem ti ON ti.itemId = e.testItem.itemId
      JOIN Launch l ON l.id = ti.launchId
      WHERE e.testCaseId = :testCaseId
      ORDER BY ti.startTime DESC
      """)
  List<TmsTestCaseExecution> findByTestCaseId(
      @Param("testCaseId") Long testCaseId
  );

  @Query(value = """
      SELECT DISTINCT ON (e.test_case_id) e.*
      FROM tms_test_case_execution e
      JOIN test_item ti ON ti.item_id = e.test_item_id
      JOIN launch l ON l.id = ti.launch_id
      JOIN tms_test_plan tp ON tp.id = l.test_plan_id
      WHERE e.test_case_id IN :testCaseIds
        AND tp.id = :testPlanId
      ORDER BY e.test_case_id, ti.start_time DESC
      """, nativeQuery = true)
  List<TmsTestCaseExecution> findLastExecutionsByTestCaseIdsAndTestPlanId(
      @Param("testCaseIds") List<Long> testCaseIds,
      @Param("testPlanId") Long testPlanId
  );

  /**
   * Test cases whose last execution in a test plan (as in
   * {@link #findLastExecutionsByTestCaseIdsAndTestPlanId}) passed or failed: the test cases the
   * Test Plan page shows as covered.
   *
   * @param testPlanId test plan ID
   * @return IDs of the covered test cases
   */
  @Query(value = """
      SELECT last_execution.test_case_id
      FROM (SELECT DISTINCT ON (e.test_case_id) e.test_case_id, r.status
            FROM tms_test_case_execution e
            JOIN test_item ti ON ti.item_id = e.test_item_id
            JOIN launch l ON l.id = ti.launch_id
            LEFT JOIN test_item_results r ON r.result_id = ti.item_id
            WHERE l.test_plan_id = :testPlanId
            ORDER BY e.test_case_id, ti.start_time DESC) last_execution
      WHERE CAST(last_execution.status AS VARCHAR) IN ('PASSED', 'FAILED')
      """, nativeQuery = true)
  List<Long> findCoveredTestCaseIdsByTestPlanId(@Param("testPlanId") Long testPlanId);

  @Query(value = """
      SELECT DISTINCT ON (e.test_case_id) e.*
      FROM tms_test_case_execution e
      JOIN test_item ti ON ti.item_id = e.test_item_id
      JOIN launch l ON l.id = ti.launch_id
      WHERE e.test_case_id IN :testCaseIds
      ORDER BY e.test_case_id, ti.start_time DESC
      """, nativeQuery = true)
  List<TmsTestCaseExecution> findLastExecutionsByTestCaseIds(
      @Param("testCaseIds") List<Long> testCaseIds
  );

  @Query(value = """
      SELECT e.*
      FROM tms_test_case_execution e
      JOIN test_item ti ON ti.item_id = e.test_item_id
      JOIN launch l ON l.id = ti.launch_id
      WHERE e.test_case_id = :testCaseId
      ORDER BY e.test_case_id, ti.start_time DESC
      LIMIT 1      
      """, nativeQuery = true)
  Optional<TmsTestCaseExecution> findLastExecutionByTestCaseId(
      @Param("testCaseId") Long testCaseId
  );

  @Query(value = """
      SELECT e.*
      FROM tms_test_case_execution e
      JOIN test_item ti ON ti.item_id = e.test_item_id
      JOIN launch l ON l.id = ti.launch_id
      JOIN tms_test_plan tp ON tp.id = l.test_plan_id
      WHERE e.test_case_id = :testCaseId
        AND tp.id = :testPlanId
      ORDER BY e.test_case_id, ti.start_time DESC
      LIMIT 1      
      """, nativeQuery = true)
  Optional<TmsTestCaseExecution> findLastExecutionByTestCaseIdAndTestPlanId(
      @Param("testCaseId") Long testCaseId,
      @Param("testPlanId") Long testPlanId
  );


  /**
   * Finds execution by test item ID.
   *
   * @param testItemId test item ID
   * @return optional test case execution
   */
  @Query("SELECT e FROM TmsTestCaseExecution e WHERE e.testItem.itemId = :testItemId")
  Optional<TmsTestCaseExecution> findByTestItemId(@Param("testItemId") Long testItemId);

  /**
   * Finds all executions by launch ID.
   *
   * @param launchId launch ID
   * @return list of executions
   */
  @Query("SELECT e FROM TmsTestCaseExecution e WHERE e.launchId = :launchId")
  List<TmsTestCaseExecution> findByLaunchId(@Param("launchId") Long launchId);

  /**
   * Finds all test case IDs that already have executions in a launch.
   *
   * @param launchId launch ID
   * @return set of test case IDs
   */
  @Query("SELECT e.testCaseId FROM TmsTestCaseExecution e WHERE e.launchId = :launchId")
  Set<Long> findTestCaseIdsByLaunchId(@Param("launchId") Long launchId);

  /**
   * Finds the test cases of the launch whose execution matches the filter. The status is the
   * result of the execution's test item; the priority is the execution's, in upper case. Each
   * group is applied only when its flag is set; the lists must not be empty.
   *
   * @param launchId         the launch ID
   * @param filterByStatus   whether to filter by status
   * @param statuses         statuses to keep
   * @param filterByPriority whether to filter by priority
   * @param priorities       upper-case priorities to keep
   * @return distinct IDs of the matching test cases
   */
  @Query(value = """
      SELECT DISTINCT e.test_case_id
      FROM tms_test_case_execution e
      LEFT JOIN test_item_results tir ON tir.result_id = e.test_item_id
      WHERE e.launch_id = :launchId
        AND (:filterByStatus = false OR CAST(tir.status AS VARCHAR) IN (:statuses))
        AND (:filterByPriority = false OR UPPER(e.priority) IN (:priorities))
      """, nativeQuery = true)
  List<Long> findTestCaseIdsByLaunchIdAndFilter(@Param("launchId") Long launchId,
      @Param("filterByStatus") boolean filterByStatus,
      @Param("statuses") Collection<String> statuses,
      @Param("filterByPriority") boolean filterByPriority,
      @Param("priorities") Collection<String> priorities);

  /**
   * Counts the executions of the launch by priority, in upper case.
   *
   * @param launchId the launch ID
   * @return one row per priority that the executions have
   */
  @Query(value = """
      SELECT UPPER(e.priority) AS priority, COUNT(*) AS count
      FROM tms_test_case_execution e
      WHERE e.launch_id = :launchId
      GROUP BY UPPER(e.priority)
      """, nativeQuery = true)
  List<TmsTestCasePriorityCount> countByLaunchIdGroupByPriority(@Param("launchId") Long launchId);

  /**
   * Finds execution by test case execution ID and launch ID.
   *
   * @param testCaseExecutionId test case execution ID
   * @param launchId            launch ID
   * @return optional execution
   */
  @Query("SELECT e FROM TmsTestCaseExecution e "
      + "WHERE e.id = :testCaseExecutionId "
      + "AND e.launchId = :launchId")
  Optional<TmsTestCaseExecution> findByTestCaseExecutionIdAndLaunchId(
      @Param("testCaseExecutionId") Long testCaseExecutionId,
      @Param("launchId") Long launchId
  );

  /**
   * Checks if execution exists for test case in launch.
   *
   * @param testCaseId test case ID
   * @param launchId   launch ID
   * @return true if exists
   */
  @Query("SELECT CASE WHEN COUNT(e) > 0 THEN true ELSE false END FROM TmsTestCaseExecution e WHERE e.testCaseId = :testCaseId AND e.launchId = :launchId")
  boolean existsByTestCaseIdAndLaunchId(
      @Param("testCaseId") Long testCaseId,
      @Param("launchId") Long launchId
  );

  /**
   * Deletes all executions by launch ID.
   *
   * @param launchId launch ID
   */
  @Modifying
  @Query("DELETE FROM TmsTestCaseExecution e WHERE e.launchId = :launchId")
  void deleteByLaunchId(@Param("launchId") Long launchId);

  /**
   * Deletes execution by test case ID and launch ID.
   *
   * @param testCaseId test case ID
   * @param launchId   launch ID
   */
  @Modifying
  @Query("DELETE FROM TmsTestCaseExecution e WHERE e.testCaseId = :testCaseId AND e.launchId = :launchId")
  void deleteByTestCaseIdAndLaunchId(
      @Param("testCaseId") Long testCaseId,
      @Param("launchId") Long launchId
  );

  /**
   * Checks if execution exists for test item.
   *
   * @param testItemId test item ID
   * @return true if exists
   */
  @Query("SELECT CASE WHEN COUNT(e) > 0 THEN true ELSE false END FROM TmsTestCaseExecution e WHERE e.testItem.itemId = :testItemId")
  boolean existsByTestItemId(@Param("testItemId") Long testItemId);

  /**
   * Counts executions in launch.
   *
   * @param launchId launch ID
   * @return count of executions
   */
  @Query("SELECT COUNT(e) FROM TmsTestCaseExecution e WHERE e.launchId = :launchId")
  Long countByLaunchId(@Param("launchId") Long launchId);

  /**
   * Finds executions by launch ID with test item loaded.
   *
   * @param launchId launch ID
   * @return list of executions with test items
   */
  @Query("SELECT e FROM TmsTestCaseExecution e LEFT JOIN FETCH e.testItem WHERE e.launchId = :launchId")
  List<TmsTestCaseExecution> findByLaunchIdWithTestItem(@Param("launchId") Long launchId);

  /**
   * Finds executions by launch ID ordered by creation.
   *
   * @param launchId launch ID
   * @return list of executions ordered by test item start time
   */
  @Query("""
      SELECT e
      FROM TmsTestCaseExecution e
      JOIN e.testItem ti
      WHERE e.launchId = :launchId
      ORDER BY ti.startTime ASC
      """)
  List<TmsTestCaseExecution> findByLaunchIdOrderByStartTime(@Param("launchId") Long launchId);

  /**
   * Finds executions by multiple launch IDs.
   *
   * @param launchIds list of launch IDs
   * @return list of executions
   */
  @Query("SELECT e FROM TmsTestCaseExecution e WHERE e.launchId IN :launchIds")
  List<TmsTestCaseExecution> findByLaunchIdIn(@Param("launchIds") List<Long> launchIds);

  /**
   * Counts executions by test case ID.
   *
   * @param testCaseId test case ID
   * @return count of executions
   */
  @Query("SELECT COUNT(e) FROM TmsTestCaseExecution e WHERE e.testCaseId = :testCaseId")
  Long countByTestCaseId(@Param("testCaseId") Long testCaseId);

  /**
   * Finds all executions for specific test cases in a launch.
   *
   * @param launchId    launch ID
   * @param testCaseIds list of test case IDs
   * @return list of executions
   */
  @Query("SELECT e FROM TmsTestCaseExecution e WHERE e.launchId = :launchId AND e.testCaseId IN :testCaseIds")
  List<TmsTestCaseExecution> findByLaunchIdAndTestCaseIdIn(
      @Param("launchId") Long launchId,
      @Param("testCaseIds") List<Long> testCaseIds
  );

  /**
   * Finds executions by launch ID with full details (test item and version).
   *
   * @param launchId launch ID
   * @return list of executions with associations loaded
   */
  @Query("""
      SELECT e
      FROM TmsTestCaseExecution e
      LEFT JOIN FETCH e.testItem ti
      WHERE e.launchId = :launchId
      ORDER BY ti.startTime ASC
      """)
  List<TmsTestCaseExecution> findByLaunchIdWithDetails(@Param("launchId") Long launchId);


  /**
   * Finds all executions by test case ID and launch ID.
   *
   * @param testCaseId test case ID
   * @param launchId   launch ID
   * @return list of executions
   */
  @Query("SELECT e FROM TmsTestCaseExecution e "
      + "WHERE e.testCaseId = :testCaseId "
      + "AND e.launchId = :launchId "
      + "ORDER BY e.id ASC")
  Page<TmsTestCaseExecution> findByTestCaseIdAndLaunchId(
      @Param("testCaseId") Long testCaseId,
      @Param("launchId") Long launchId,
      Pageable pageable
  );

  /**
   * Checks if execution exists for test case in launch.
   *
   * @param testCaseExecutionId test case execution ID
   * @param launchId            launch ID
   * @return true if exists
   */
  @Query("SELECT CASE WHEN COUNT(e) > 0 THEN true ELSE false END FROM TmsTestCaseExecution e WHERE e.id = :testCaseExecutionId AND e.launchId = :launchId")
  boolean existsByTestCaseExecutionIdAndLaunchId(
      @Param("testCaseExecutionId") Long testCaseExecutionId,
      @Param("launchId") Long launchId
  );

  /**
   * Finds which of the given executions belong to the launch.
   *
   * @param testCaseExecutionIds test case execution IDs
   * @param launchId             launch ID
   * @return IDs of the executions that exist in the launch
   */
  @Query("SELECT e.id FROM TmsTestCaseExecution e WHERE e.id IN :testCaseExecutionIds AND e.launchId = :launchId")
  List<Long> findIdsByIdInAndLaunchId(
      @Param("testCaseExecutionIds") List<Long> testCaseExecutionIds,
      @Param("launchId") Long launchId
  );

  /**
   * Aggregates execution counts by status for a given launch.
   */
  @Query("SELECT e.testItem.itemResults.status as status, COUNT(e) as count " +
      "FROM TmsTestCaseExecution e " +
      "WHERE e.launchId = :launchId " +
      "GROUP BY e.testItem.itemResults.status")
  List<TmsTestCaseExecutionStatusCount> findTestCaseExecutionCountsByLaunchId(@Param("launchId") Long launchId);

  @Query("SELECT e.launchId as launchId, e.testItem.itemResults.status as status, COUNT(e) as count " +
      "FROM TmsTestCaseExecution e " +
      "WHERE e.launchId IN :launchIds " +
      "GROUP BY e.launchId, e.testItem.itemResults.status")
  List<TmsTestCaseExecutionStatusCountByLaunch> findTestCaseExecutionCountsByLaunchIds(@Param("launchIds") List<Long> launchIds);

  List<TmsTestCaseExecution> findAllByLaunchIdAndTestCaseId(Long launchId, long testCaseId);
}
