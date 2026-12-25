package com.epam.reportportal.base.infrastructure.persistence.commons.querygen;

import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.GeneralCriteriaConstant.CRITERIA_START_TIME;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.LaunchCriteriaConstant.CRITERIA_RETENTION_POLICY;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.TestItemCriteriaConstant.CRITERIA_PATTERN_TEMPLATE_NAME;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.TestItemCriteriaConstant.CRITERIA_TEST_CASE_ID;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsMilestoneCriteriaConstant.CRITERIA_TMS_MILESTONE_COMPLETED;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestCaseCriteriaConstant.CRITERIA_TMS_TEST_CASE_DISPLAY_ID;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestPlanCriteriaConstant.CRITERIA_TMS_TEST_PLAN_NAME;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestPlanCriteriaConstant.CRITERIA_TMS_TEST_PLAN_NAME_OR_MILESTONE_NAME;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.LAUNCH;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_MILESTONE;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_CASE;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.epam.reportportal.base.infrastructure.persistence.jooq.enums.JRetentionPolicyEnum;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.google.common.collect.Lists;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.Sort;


/**
 * @author <a href="mailto:pavel_bortnik@epam.com">Pavel Bortnik</a>
 */
class FilterConditionTest {

  @Test
  public void testInBuilder() {
    FilterCondition condition = FilterCondition.builder()
        .in("criteria", Lists.newArrayList(1, 2, 3)).build();
    assertEquals("criteria", condition.getSearchCriteria());
    assertEquals(Condition.IN, condition.getCondition());
    assertEquals("1,2,3", condition.getValue());
  }

  @Test
  public void testEqBuilder() {
    FilterCondition condition = FilterCondition.builder().eq("criteria", "value").build();
    assertEquals("criteria", condition.getSearchCriteria());
    assertEquals(Condition.EQUALS, condition.getCondition());
    assertEquals("value", condition.getValue());
  }

  @Test
  void testCaseIdValueCastsToHash() {
    CriteriaHolder criteriaHolder = FilterTarget.TEST_ITEM_TARGET
        .getCriteriaByFilter(CRITERIA_TEST_CASE_ID)
        .orElseThrow();

    assertEquals("testCaseId".hashCode(), criteriaHolder.castValue("testCaseId"));
  }

  @Test
  void tmsTestCaseDisplayIdIsSupported() {
    CriteriaHolder criteriaHolder = FilterTarget.TMS_TEST_CASE_TARGET
        .getCriteriaByFilter(CRITERIA_TMS_TEST_CASE_DISPLAY_ID)
        .orElseThrow();

    assertEquals(CRITERIA_TMS_TEST_CASE_DISPLAY_ID, criteriaHolder.getFilterCriteria());
    assertEquals(String.class, criteriaHolder.getDataType());
    assertEquals(TMS_TEST_CASE.DISPLAY_ID.getQualifiedName().toString(), criteriaHolder.getQueryCriteria());
  }

  @Test
  void retentionPolicyFilterTargetsLaunchColumn() {
    CriteriaHolder criteriaHolder = FilterTarget.LAUNCH_TARGET
        .getCriteriaByFilter(CRITERIA_RETENTION_POLICY)
        .orElseThrow();

    assertEquals(CRITERIA_RETENTION_POLICY, criteriaHolder.getFilterCriteria());
    assertEquals(JRetentionPolicyEnum.class, criteriaHolder.getDataType());
    assertEquals(LAUNCH.RETENTION_POLICY.getQualifiedName().toString(),
        criteriaHolder.getQueryCriteria());
    assertEquals(JRetentionPolicyEnum.IMPORTANT, criteriaHolder.castValue("important"));
    assertEquals(JRetentionPolicyEnum.REGULAR, criteriaHolder.castValue("REGULAR"));

    ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> criteriaHolder.castValue("UNKNOWN"));
    assertEquals(ErrorType.INCORRECT_FILTER_PARAMETERS, exception.getErrorType());
  }

  @Test
  void retentionPolicyEqualsAndInConditionsUseRetentionPolicyColumn() {
    String equalsSql = render(FilterCondition.builder()
        .eq(CRITERIA_RETENTION_POLICY, "important")
        .build());
    assertEquals(
        "\"public\".\"launch\".\"retention_policy\" = cast('IMPORTANT' as \"public\".\"retention_policy_enum\")",
        equalsSql);

    String notEqualsSql = render(FilterCondition.builder()
        .withCondition(Condition.NOT_EQUALS)
        .withSearchCriteria(CRITERIA_RETENTION_POLICY)
        .withValue("REGULAR")
        .build());
    assertEquals(
        "\"public\".\"launch\".\"retention_policy\" <> cast('REGULAR' as \"public\".\"retention_policy_enum\")",
        notEqualsSql);

    String inSql = render(FilterCondition.builder()
        .in(CRITERIA_RETENTION_POLICY, Lists.newArrayList("IMPORTANT", "regular"))
        .build());
    assertEquals(
        "\"public\".\"launch\".\"retention_policy\" in ("
            + "cast('IMPORTANT' as \"public\".\"retention_policy_enum\"), "
            + "cast('REGULAR' as \"public\".\"retention_policy_enum\"))",
        inSql);
  }

  @Test
  void containsBindsEscapedPatternAsParameter() {
    org.jooq.Condition condition = FilterCondition.builder()
        .withCondition(Condition.CONTAINS)
        .withSearchCriteria("name")
        .withValue("100%_a'b\\c")
        .build()
        .toCondition(FilterTarget.LAUNCH_TARGET)
        .get(ConditionType.WHERE);

    org.jooq.Query query = DSL.using(SQLDialect.POSTGRES).selectOne().where(condition);
    assertEquals(java.util.List.of("%100\\%\\_a'b\\\\c%"), query.getBindValues());
    assertFalse(query.getSQL().contains("100"));
  }

  @Test
  void existsOnPlainColumnHonoursExplicitFalse() {
    assertEquals("\"public\".\"tms_test_plan\".\"milestone_id\" is not null",
        renderTmsTestPlan(Condition.EXISTS, false, "true"));
    assertEquals("\"public\".\"tms_test_plan\".\"milestone_id\" is null",
        renderTmsTestPlan(Condition.EXISTS, false, "false"));
    assertEquals("\"public\".\"tms_test_plan\".\"milestone_id\" is null",
        renderTmsTestPlan(Condition.EXISTS, false, " FALSE "));
  }

  @Test
  void existsOnPlainColumnKeepsMeaningForNonBooleanValues() {
    // existing clients send ids/flags like "1", "10" or "0" with `ex` (e.g. filter.!ex.retryParentId=10)
    for (String value : new String[] {"1", "10", "0", "TRUE"}) {
      assertEquals("\"public\".\"tms_test_plan\".\"milestone_id\" is not null",
          renderTmsTestPlan(Condition.EXISTS, false, value), value);
    }
    assertEquals("not (\"public\".\"tms_test_plan\".\"milestone_id\" is not null)",
        renderTmsTestPlan(Condition.EXISTS, true, "10"));
  }

  @Test
  void tmsTestPlanMilestoneIdSupportsEqualsAndIn() {
    assertEquals("\"public\".\"tms_test_plan\".\"milestone_id\" = 12",
        renderTmsTestPlan(Condition.EQUALS, false, "12"));
    assertEquals("\"public\".\"tms_test_plan\".\"milestone_id\" in (1, 2)",
        renderTmsTestPlan(Condition.IN, false, "1,2"));
  }

  @Test
  void existsOnAggregateCriteriaIsUnchanged() {
    String sql = DSL.using(SQLDialect.POSTGRES)
        .renderInlined(FilterCondition.builder()
            .withCondition(Condition.EXISTS)
            .withSearchCriteria("ticketId")
            .withValue("false")
            .build()
            .toCondition(FilterTarget.TEST_ITEM_TARGET)
            .get(ConditionType.HAVING));
    assertTrue(sql.startsWith("coalesce(array_length(array_remove(array_agg("), sql);
    assertTrue(sql.endsWith(", null), 1), 0) = 0"), sql);

  }

  private static String renderTmsTestPlan(Condition condition, boolean negative, String value) {
    return DSL.using(SQLDialect.POSTGRES)
        .renderInlined(FilterCondition.builder()
            .withCondition(condition)
            .withNegative(negative)
            .withSearchCriteria("milestoneId")
            .withValue(value)
            .build()
            .toCondition(FilterTarget.TMS_TEST_PLAN_TARGET)
            .get(ConditionType.WHERE));
  }

  @Test
  void tmsMilestoneNameOrTestPlanNameMatchesMilestoneAndPlanNamesWithoutJoin() {
    CriteriaHolder criteriaHolder = FilterTarget.TMS_MILESTONE_TARGET
        .getCriteriaByFilter("nameOrTestPlanName")
        .orElseThrow();
    assertTrue(criteriaHolder.getJoinChain().isEmpty());

    String sql = DSL.using(SQLDialect.POSTGRES)
        .renderInlined(FilterCondition.builder()
            .withCondition(Condition.CONTAINS)
            .withSearchCriteria("nameOrTestPlanName")
            .withValue("smoke")
            .build()
            .toCondition(FilterTarget.TMS_MILESTONE_TARGET)
            .get(ConditionType.WHERE));

    assertTrue(sql.contains("concat_ws(chr(10), \"public\".\"tms_milestone\".\"name\""), sql);
    assertTrue(sql.contains("string_agg(\"public\".\"tms_test_plan\".\"name\", chr(10))"), sql);
    assertTrue(sql.contains(
        "\"public\".\"tms_test_plan\".\"milestone_id\" = \"public\".\"tms_milestone\".\"id\""),
        sql);
    assertTrue(sql.contains("ilike '%smoke%'"), sql);
  }

  private static String render(FilterCondition filterCondition) {
    return DSL.using(SQLDialect.POSTGRES)
        .renderInlined(filterCondition.toCondition(FilterTarget.LAUNCH_TARGET)
            .get(ConditionType.WHERE));
  }

  @Test
  void tmsTestPlanNameOrMilestoneNameIsSupported() {
    CriteriaHolder criteriaHolder = FilterTarget.TMS_TEST_PLAN_TARGET
        .getCriteriaByFilter(CRITERIA_TMS_TEST_PLAN_NAME_OR_MILESTONE_NAME)
        .orElseThrow();

    assertEquals(CRITERIA_TMS_TEST_PLAN_NAME_OR_MILESTONE_NAME, criteriaHolder.getFilterCriteria());
    assertEquals(String.class, criteriaHolder.getDataType());
    assertEquals(criteriaHolder.getQueryCriteria(), criteriaHolder.getAggregateCriteria());
    assertEquals(1, criteriaHolder.getJoinChain().size());
    assertEquals(TMS_MILESTONE, criteriaHolder.getJoinChain().get(0).getTable());
  }

  @Test
  void tmsTestPlanNameOrMilestoneNameIsRejectedAsSortParameter() {
    assertTrue(FilterTarget.TMS_TEST_PLAN_TARGET
        .getCriteriaByFilter(CRITERIA_TMS_TEST_PLAN_NAME_OR_MILESTONE_NAME)
        .orElseThrow()
        .isSortingDisabled());

    ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> QueryBuilder.newBuilder(FilterTarget.TMS_TEST_PLAN_TARGET)
            .with(Sort.by(CRITERIA_TMS_TEST_PLAN_NAME_OR_MILESTONE_NAME)));
    assertEquals(ErrorType.INCORRECT_SORTING_PARAMETERS, exception.getErrorType());

    ReportPortalException wrapperException = assertThrows(ReportPortalException.class,
        () -> QueryBuilder.newBuilder(FilterTarget.TMS_TEST_PLAN_TARGET)
            .withWrapperSort(Sort.by(CRITERIA_TMS_TEST_PLAN_NAME_OR_MILESTONE_NAME)));
    assertEquals(ErrorType.INCORRECT_SORTING_PARAMETERS, wrapperException.getErrorType());
  }

  @Test
  void tmsTestPlanNameIsSortable() {
    assertFalse(FilterTarget.TMS_TEST_PLAN_TARGET
        .getCriteriaByFilter(CRITERIA_TMS_TEST_PLAN_NAME)
        .orElseThrow()
        .isSortingDisabled());

    String sql = DSL.using(SQLDialect.POSTGRES)
        .renderInlined(QueryBuilder.newBuilder(FilterTarget.TMS_TEST_PLAN_TARGET)
            .with(Sort.by(CRITERIA_TMS_TEST_PLAN_NAME))
            .build());
    assertTrue(sql.contains("order by lower("), sql);
  }

  @Test
  void testCaseIdAllowsOnlyEqualsConditions() {
    CriteriaHolder criteriaHolder = FilterTarget.TEST_ITEM_TARGET
        .getCriteriaByFilter(CRITERIA_TEST_CASE_ID)
        .orElseThrow();

    criteriaHolder.validateCondition(Condition.EQUALS, ErrorType.INCORRECT_FILTER_PARAMETERS);
    criteriaHolder.validateCondition(Condition.NOT_EQUALS, ErrorType.INCORRECT_FILTER_PARAMETERS);
    assertThrows(ReportPortalException.class,
        () -> criteriaHolder.validateCondition(Condition.CONTAINS,
            ErrorType.INCORRECT_FILTER_PARAMETERS));
  }

  @Test
  void tmsMilestoneCompletedSortsCompletedMilestonesLast() {
    CriteriaHolder criteriaHolder = FilterTarget.TMS_MILESTONE_TARGET
        .getCriteriaByFilter(CRITERIA_TMS_MILESTONE_COMPLETED)
        .orElseThrow();
    assertEquals(Boolean.class, criteriaHolder.getDataType());

    String sql = DSL.using(SQLDialect.POSTGRES)
        .renderInlined(QueryBuilder.newBuilder(FilterTarget.TMS_MILESTONE_TARGET)
            .with(Sort.by(Sort.Order.asc(CRITERIA_TMS_MILESTONE_COMPLETED),
                Sort.Order.desc("startDate")))
            .build());

    // No lower() and no bound varchar: both fail on the tms_milestone_status enum.
    assertTrue(sql.contains("order by (\"public\".\"tms_milestone\".\"status\" = 'COMPLETED') asc, "
        + "\"public\".\"tms_milestone\".\"start_date\" desc"), sql);
  }

  @ParameterizedTest
  @ValueSource(strings = {"1,2;3;+03:00", "1;2,3;+03:00"})
  void betweenWithBothSeparatorsIsRejectedAsIncorrectFilter(String value) {
    FilterCondition filterCondition = new FilterCondition(Condition.BETWEEN, false, value,
        CRITERIA_START_TIME);

    ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> filterCondition.toCondition(FilterTarget.LAUNCH_TARGET));
    assertEquals(ErrorType.INCORRECT_FILTER_PARAMETERS, exception.getErrorType());
  }

  @ParameterizedTest
  @ValueSource(strings = {"1,2", "-1440;0;+03:00"})
  void betweenWithOneSeparatorIsAccepted(String value) {
    FilterCondition filterCondition = new FilterCondition(Condition.BETWEEN, false, value,
        CRITERIA_START_TIME);

    assertFalse(filterCondition.toCondition(FilterTarget.LAUNCH_TARGET).isEmpty());
  }

  @Test
  void splitValuesUnescapesOnlyCommas() {
    assertArrayEquals(new String[]{"a", "b"}, Condition.splitValues("a,b"));
    assertArrayEquals(
        new String[]{"The quick, brown fox jumps over a lazy dog. DJs flock b"},
        Condition.splitValues("The quick\\, brown fox jumps over a lazy dog. DJs flock b"));
    assertArrayEquals(new String[]{"a,b", "c"}, Condition.splitValues("a\\,b,c"));
    // backslash itself is not special: only "\," is an escaped comma
    assertArrayEquals(new String[]{"a\\,b"}, Condition.splitValues("a\\\\,b"));
    assertArrayEquals(new String[]{"a\\\\,b"}, Condition.splitValues("a\\\\\\,b"));
    assertArrayEquals(new String[]{"a\\nb"}, Condition.splitValues("a\\nb"));
    assertArrayEquals(new String[]{"a\\"}, Condition.splitValues("a\\"));
  }

  @Test
  void anyPatternNameWithEscapedCommaCastsToSingleValue() {
    CriteriaHolder criteriaHolder = FilterTarget.TEST_ITEM_TARGET
        .getCriteriaByFilter(CRITERIA_PATTERN_TEMPLATE_NAME)
        .orElseThrow();

    Object[] casted = (Object[]) Condition.ANY.castValue(
        criteriaHolder,
        "The quick\\, brown fox jumps over a lazy dog. DJs flock b,other",
        ErrorType.INCORRECT_FILTER_PARAMETERS);

    assertArrayEquals(
        new Object[]{"The quick, brown fox jumps over a lazy dog. DJs flock b", "other"},
        casted);
  }
}
