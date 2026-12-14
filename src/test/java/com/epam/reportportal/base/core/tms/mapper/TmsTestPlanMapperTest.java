package com.epam.reportportal.base.core.tms.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import com.epam.reportportal.base.core.tms.dto.DuplicateTmsTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationResultRS;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsMilestone;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestPlan;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestPlanWithStatistic;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class TmsTestPlanMapperTest {

  private final TmsTestPlanMapper mapper = new TmsTestPlanMapperImpl(
      mock(TmsTestPlanAttributeMapper.class), mock(TmsTestPlanExecutionMapper.class));

  @Test
  void convertToRS_withMilestone_exposesMilestoneIdAndName() {
    var result = mapper.convertToRS(testPlan(milestone()));

    assertEquals(6L, result.getMilestoneId());
    assertEquals(6L, result.getMilestone().getId());
    assertEquals("Release 24.2 Beta", result.getMilestone().getName());
    assertNull(result.getMilestone().getType());
    assertNull(result.getMilestone().getStartDate());
    assertNull(result.getMilestone().getProductVersion());
  }

  @Test
  void convertTmsTestPlanWithStatisticToRS_withMilestone_exposesMilestoneIdAndName() {
    var result = mapper.convertTmsTestPlanWithStatisticToRS(
        TmsTestPlanWithStatistic.of(testPlan(milestone()), null));

    assertEquals(6L, result.getMilestoneId());
    assertEquals(6L, result.getMilestone().getId());
    assertEquals("Release 24.2 Beta", result.getMilestone().getName());
  }

  @Test
  void convertTmsTestPlanWithStatisticToRS_withoutMilestone_leavesMilestoneEmpty() {
    var result = mapper.convertTmsTestPlanWithStatisticToRS(
        TmsTestPlanWithStatistic.of(testPlan(null), null));

    assertNull(result.getMilestoneId());
    assertNull(result.getMilestone());
  }

  @Test
  void buildDuplicateTestPlanResponse_countsOnlyTheLinkedTestCases() {
    // a test case deleted while the copy is made is attempted but not linked
    var statistic = BatchTestCaseOperationResultRS.builder().totalCount(2).successCount(1)
        .failureCount(1).build();

    var result = mapper.buildDuplicateTestPlanResponse(testPlan(milestone()), statistic);

    assertEquals(1L, result.getExecutionStatistic().getTotal());
    assertEquals(2, result.getDuplicationStatistic().getTotalCount());
  }

  @Test
  void duplicateTestPlanRQ_keepsAnEmptyPriorityListWhenSerialized() {
    var request = new DuplicateTmsTestPlanRQ();
    request.setName("Nothing checked");
    request.setPriorities(List.of());

    var json = JsonMapper.builder().build().writeValueAsString(request);

    assertTrue(json.contains("\"priorities\":[]"), json);
  }

  private static TmsMilestone milestone() {
    var milestone = new TmsMilestone();
    milestone.setId(6L);
    milestone.setName("Release 24.2 Beta");
    return milestone;
  }

  private static TmsTestPlan testPlan(TmsMilestone milestone) {
    var testPlan = new TmsTestPlan();
    testPlan.setId(17L);
    testPlan.setName("Smoke regression");
    testPlan.setMilestone(milestone);
    return testPlan;
  }
}
