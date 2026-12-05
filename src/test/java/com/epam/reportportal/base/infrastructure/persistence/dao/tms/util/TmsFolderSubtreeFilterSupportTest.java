/*
 * Copyright 2026 EPAM Systems
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.epam.reportportal.base.infrastructure.persistence.dao.tms.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.ConditionType;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.ConvertibleCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterTarget;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.util.TmsFolderSubtreeFilterSupport.FolderSubtreeCondition;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCase;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseExecution;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jooq.Operator;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;

class TmsFolderSubtreeFilterSupportTest {

  private static final String CRITERIA = "testFolderIdWithSubfolders";

  @Test
  void withTestFolderSubtree_NoCriteria_FilterUnchanged() {
    var filter = filter(TmsTestCase.class,
        new FilterCondition(Condition.EQUALS, false, "4", "testFolderId"));

    assertSame(filter, TmsFolderSubtreeFilterSupport.withTestFolderSubtree(filter, 1L));
    assertNull(TmsFolderSubtreeFilterSupport.withTestFolderSubtree(null, 1L));
  }

  @Test
  void withTestFolderSubtree_Equals_ReplacedWithSubtreeCondition() {
    var priority = new FilterCondition(Condition.IN, false, "HIGH", "priority");
    var filter = filter(TmsTestCase.class, priority,
        new FilterCondition(Condition.EQUALS, false, " 4 ", CRITERIA));

    var result = TmsFolderSubtreeFilterSupport.withTestFolderSubtree(filter, 1L);

    assertEquals(2, result.getFilterConditions().size());
    assertSame(priority, result.getFilterConditions().get(0));
    var subtree = assertInstanceOf(FolderSubtreeCondition.class,
        result.getFilterConditions().get(1));
    assertEquals(4L, subtree.getFolderId());
    assertEquals(CRITERIA, subtree.getCriteria());
    assertEquals(Operator.AND, subtree.getOperator());
    var all = subtree.getAllConditions();
    assertEquals(1, all.size());
    assertEquals(CRITERIA, all.get(0).getSearchCriteria());
    assertEquals("4", all.get(0).getValue());
  }

  @Test
  void withTestFolderSubtree_KeepsFilterId() {
    var filter = new Filter(7L, TmsTestCase.class, new ArrayList<>(List.of(
        new FilterCondition(Condition.EQUALS, false, "4", CRITERIA))));

    var result = TmsFolderSubtreeFilterSupport.withTestFolderSubtree(filter, 1L);

    assertEquals(7L, result.getId());
    assertEquals(FilterTarget.TMS_TEST_CASE_TARGET, result.getTarget());
  }

  @Test
  void withTestFolderSubtree_NotANumber_IncorrectFilterParameters() {
    var filter = filter(TmsTestCase.class,
        new FilterCondition(Condition.EQUALS, false, "abc", CRITERIA));

    var exception = assertThrows(ReportPortalException.class,
        () -> TmsFolderSubtreeFilterSupport.withTestFolderSubtree(filter, 1L));
    assertTrue(exception.getMessage().contains("abc"));
  }

  @Test
  void withTestFolderSubtree_OtherCondition_LeftForValidation() {
    // "in" is not allowed for the criteria: the condition stays and fails in the query builder
    var in = new FilterCondition(Condition.IN, false, "4,5", CRITERIA);
    var filter = filter(TmsTestCase.class, in);

    assertSame(filter, TmsFolderSubtreeFilterSupport.withTestFolderSubtree(filter, 1L));
    assertThrows(ReportPortalException.class,
        () -> in.toCondition(FilterTarget.TMS_TEST_CASE_TARGET));
  }

  @Test
  void testFolderSubtreeCondition_RecursiveOverFoldersOfTheProject() {
    var filter = TmsFolderSubtreeFilterSupport.withTestFolderSubtree(filter(TmsTestCase.class,
        new FilterCondition(Condition.EQUALS, false, "4", CRITERIA)), 1L);

    var sql = render(filter.getFilterConditions().get(0));

    assertTrue(sql.contains("\"tms_test_case\".\"test_folder_id\" in ("), sql);
    assertTrue(sql.contains("with recursive \"tms_folder_subtree\"(\"id\")"), sql);
    assertTrue(sql.contains("\"tms_subtree_root\".\"id\" = 4"), sql);
    assertTrue(sql.contains("\"tms_subtree_root\".\"project_id\" = 1"), sql);
    assertTrue(sql.contains(
        "\"tms_subtree_child\".\"parent_id\" = \"tms_folder_subtree\".\"id\""), sql);
    assertTrue(sql.contains("\"tms_subtree_child\".\"project_id\" = 1"), sql);
  }

  @Test
  void withLaunchFolderSubtree_RecursiveOverSuiteItemsOfTheLaunch() {
    var filter = TmsFolderSubtreeFilterSupport.withLaunchFolderSubtree(
        filter(TmsTestCaseExecution.class,
            new FilterCondition(Condition.EQUALS, false, "10008", CRITERIA)), 203L);

    var subtree = assertInstanceOf(FolderSubtreeCondition.class,
        filter.getFilterConditions().get(0));
    assertEquals(10008L, subtree.getFolderId());
    var sql = render(subtree);

    assertTrue(sql.contains("\"test_item\".\"parent_id\" in ("), sql);
    assertTrue(sql.contains("with recursive \"tms_folder_subtree\"(\"id\")"), sql);
    assertTrue(sql.contains("\"tms_subtree_root_item\".\"item_id\" = 10008"), sql);
    assertTrue(sql.contains("\"tms_subtree_root_item\".\"launch_id\" = 203"), sql);
    assertTrue(sql.contains("\"tms_subtree_child_item\".\"launch_id\" = 203"), sql);
    assertTrue(sql.contains("\"tms_subtree_child_item\".\"type\" = cast('suite'"), sql);
  }

  @Test
  void withLaunchFolderSubtree_TestCaseCriteriaOfOtherTargetNotTouched() {
    var filter = filter(TmsTestCaseExecution.class,
        new FilterCondition(Condition.EQUALS, false, "10008", "testFolderId"));

    assertSame(filter, TmsFolderSubtreeFilterSupport.withLaunchFolderSubtree(filter, 203L));
  }

  private static String render(ConvertibleCondition condition) {
    var jooqCondition = condition.toCondition(FilterTarget.TMS_TEST_CASE_TARGET)
        .get(ConditionType.WHERE);
    return DSL.using(SQLDialect.POSTGRES).renderInlined(jooqCondition)
        .toLowerCase(Locale.ROOT);
  }

  private static Filter filter(Class<?> target, ConvertibleCondition... conditions) {
    return new Filter(target, new ArrayList<>(List.of(conditions)));
  }
}
