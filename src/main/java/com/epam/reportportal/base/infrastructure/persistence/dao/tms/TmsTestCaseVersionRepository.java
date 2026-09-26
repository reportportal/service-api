package com.epam.reportportal.base.infrastructure.persistence.dao.tms;

import com.epam.reportportal.base.infrastructure.persistence.dao.ReportPortalRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseDefaultVersionTestCaseId;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseVersion;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TmsTestCaseVersionRepository extends ReportPortalRepository<TmsTestCaseVersion, Long> {

  @Query("SELECT tcv FROM TmsTestCaseVersion tcv "
      + "LEFT JOIN FETCH tcv.manualScenario ms "
      + "LEFT JOIN FETCH ms.textScenario ts "
      + "LEFT JOIN FETCH ms.stepsScenario ss "
      + "LEFT JOIN FETCH ms.attributes t "
      + "WHERE tcv.testCase.id = :testCaseId "
      + "AND tcv.isDefault = true"
  )
  Optional<TmsTestCaseVersion> findDefaultVersionByTestCaseId(@Param("testCaseId") Long testCaseId);

  @Query("SELECT new com.epam.reportportal.base.infrastructure.persistence.entity.tms."
      + "TmsTestCaseDefaultVersionTestCaseId(tcv, tcv.testCase.id) "
      + "FROM TmsTestCaseVersion tcv "
      + "LEFT JOIN FETCH tcv.manualScenario ms "
      + "LEFT JOIN FETCH ms.textScenario ts "
      + "LEFT JOIN FETCH ms.stepsScenario ss "
      + "LEFT JOIN FETCH ms.attributes t "
      + "WHERE tcv.testCase.id IN (:testCaseIds) "
      + "AND tcv.isDefault = true"
  )
  List<TmsTestCaseDefaultVersionTestCaseId> findDefaultVersionsByTestCaseIds(
      @Param("testCaseIds") List<Long> testCaseIds
  );

  /**
   * Locks the version row for the rest of the caller's transaction, so two requests that score the same version one
   * after the other cannot both replace its scores at the same moment.
   * <p>
   * Example: {@code findByIdForUpdate(5L); deleteScoresOf(5L); saveScoresOf(5L);}
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT tcv FROM TmsTestCaseVersion tcv WHERE tcv.id = :id")
  Optional<TmsTestCaseVersion> findByIdForUpdate(@Param("id") Long id);

  @Modifying
  @Query("DELETE FROM TmsTestCaseVersion tcv WHERE tcv.testCase.id = :testCaseId")
  void deleteAllByTestCaseId(@Param("testCaseId") Long testCaseId);

  @Modifying
  @Query("DELETE FROM TmsTestCaseVersion tcv WHERE tcv.testCase.id IN (:testCaseIds)")
  void deleteAllByTestCaseIds(@Param("testCaseIds") List<Long> testCaseIds);

  @Modifying
  @Query(value = "DELETE FROM tms_test_case_version tcv "
      + "WHERE tcv.test_case_id IN ("
      + "  SELECT tc.id FROM tms_test_case tc "
      + "  WHERE tc.test_folder_id IN ("
      + "    WITH RECURSIVE folder_hierarchy AS ("
      + "      SELECT tf.id FROM tms_test_folder tf "
      + "      JOIN project p ON tf.project_id = p.id "
      + "      WHERE tf.id = :folderId AND p.id = :projectId "
      + "      UNION ALL "
      + "      SELECT tf.id FROM tms_test_folder tf "
      + "      JOIN folder_hierarchy fh ON tf.parent_id = fh.id "
      + "    ) "
      + "    SELECT id FROM folder_hierarchy "
      + "  ) "
      + ") ",
      nativeQuery = true)
  void deleteTestCaseVersionsByTestFolderId(@Param("projectId") Long projectId,
      @Param("folderId") Long folderId);
}
