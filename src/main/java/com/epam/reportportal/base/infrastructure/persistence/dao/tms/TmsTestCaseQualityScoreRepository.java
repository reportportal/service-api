package com.epam.reportportal.base.infrastructure.persistence.dao.tms;

import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseQualityScore;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface TmsTestCaseQualityScoreRepository extends JpaRepository<TmsTestCaseQualityScore, Long> {

  List<TmsTestCaseQualityScore> findByTestCaseVersionId(Long testCaseVersionId);

  @Query("select s from TmsTestCaseQualityScore s join fetch s.criterion "
      + "where s.testCaseVersion.id in :testCaseVersionIds")
  List<TmsTestCaseQualityScore> findByTestCaseVersionIdIn(@Param("testCaseVersionIds") Collection<Long> testCaseVersionIds);

  /**
   * Deletes the scores of the version straight away, before anything the caller saves next. A derived
   * {@code deleteBy...} would only queue the delete, and Hibernate runs queued inserts first, so re-scoring a version
   * would hit the unique (version, criterion) index.
   * <p>
   * Example: {@code deleteByTestCaseVersionId(5L); saveAll(newScoresOfVersion5);}
   */
  @Modifying(flushAutomatically = true)
  @Query("delete from TmsTestCaseQualityScore s where s.testCaseVersion.id = :testCaseVersionId")
  void deleteByTestCaseVersionId(@Param("testCaseVersionId") Long testCaseVersionId);

  boolean existsByCriterionStandardProjectId(Long projectId);

  @Query("select distinct s.criterion.id from TmsTestCaseQualityScore s where s.criterion.id in :criterionIds")
  List<Long> findDistinctCriterionIdsIn(@Param("criterionIds") Collection<Long> criterionIds);
}
