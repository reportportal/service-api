package com.epam.reportportal.base.infrastructure.persistence.dao.tms;

import com.epam.reportportal.base.infrastructure.persistence.entity.aifactory.Pipeline;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.PipelineStageTestCase;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCase;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.enums.TmsTestCaseStatus;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface PipelineStageTestCaseRepository extends JpaRepository<PipelineStageTestCase, Long> {

  List<PipelineStageTestCase> findByStage_Iteration_Id(Long iterationId);

  /**
   * Deletes the links of the stage straight away, before anything the caller saves next. A derived
   * {@code deleteBy...} would only queue the delete, and Hibernate runs queued inserts first, so re-linking the same
   * test case to the stage would hit the unique (stage, test case) index.
   * <p>
   * Example: {@code deleteByStage_Id(7L); saveAll(linksOfStage7);}
   */
  @Modifying(flushAutomatically = true)
  @Query("DELETE FROM PipelineStageTestCase l WHERE l.stage.id = :stageId")
  void deleteByStage_Id(@Param("stageId") Long stageId);

  /**
   * The test cases linked to the given stage, e.g. the ones an Upload stage created.
   */
  @Query("SELECT l.testCase FROM PipelineStageTestCase l WHERE l.stage.id = :stageId")
  List<TmsTestCase> findTestCasesByStageId(@Param("stageId") Long stageId);

  /**
   * The pipelines whose stages list the test case, the pipeline of the earliest iteration first: that one produced
   * the case, e.g. the Test case generation pipeline, ahead of a later automation pipeline that lists it too.
   */
  @Query("SELECT l.stage.iteration.pipeline FROM PipelineStageTestCase l WHERE l.testCase.id = :testCaseId "
      + "ORDER BY l.stage.iteration.id ASC")
  List<Pipeline> findPipelinesByTestCaseIdOldestIterationFirst(@Param("testCaseId") Long testCaseId);

  /**
   * Ids of the iterations that have any of the given test cases linked to one of their stages.
   */
  @Query("SELECT DISTINCT l.stage.iteration.id FROM PipelineStageTestCase l WHERE l.testCase.id IN :testCaseIds")
  List<Long> findIterationIdsByTestCaseIdIn(@Param("testCaseIds") Collection<Long> testCaseIds);

  /**
   * The iteration that created each of the given test cases: the earliest iteration whose stage lists the case,
   * e.g. {@code {106 -> 31}} for TC106 uploaded by Iteration #1. Cases no iteration lists are absent.
   */
  @Query("SELECT l.testCase.id AS testCaseId, MIN(l.stage.iteration.id) AS iterationId "
      + "FROM PipelineStageTestCase l WHERE l.testCase.id IN :testCaseIds GROUP BY l.testCase.id")
  List<TestCaseIteration> findCreatingIterationIdsByTestCaseIdIn(@Param("testCaseIds") Collection<Long> testCaseIds);

  interface TestCaseIteration {
    Long getTestCaseId();

    Long getIterationId();
  }

  /**
   * Batched per-iteration test case counts: distinct linked test cases and how many of them are
   * currently {@code READY}. Iterations without links are absent from the result.
   */
  @Query("SELECT l.stage.iteration.id AS iterationId, COUNT(DISTINCT l.testCase.id) AS testCasesCount, "
      + "COUNT(DISTINCT CASE WHEN l.testCase.status = :readyStatus THEN l.testCase.id END) AS readyCount "
      + "FROM PipelineStageTestCase l WHERE l.stage.iteration.id IN :iterationIds "
      + "GROUP BY l.stage.iteration.id")
  List<IterationTestCaseCounts> countTestCasesByIterationIdIn(
      @Param("iterationIds") Collection<Long> iterationIds,
      @Param("readyStatus") TmsTestCaseStatus readyStatus);

  interface IterationTestCaseCounts {
    Long getIterationId();

    Long getTestCasesCount();

    Long getReadyCount();
  }
}
