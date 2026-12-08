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

import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestCaseCriteriaConstant.CRITERIA_TMS_TEST_CASE_FOLDER_ID_WITH_SUBFOLDERS;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestCaseExecutionCriteriaConstant.CRITERIA_TMS_TEST_CASE_EXECUTION_TEST_FOLDER_ID_WITH_SUBFOLDERS;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TEST_ITEM;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_CASE;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_FOLDER;

import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.ConditionType;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.ConvertibleCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterTarget;
import com.epam.reportportal.base.infrastructure.persistence.jooq.enums.JTestItemTypeEnum;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongFunction;
import org.jooq.CommonTableExpression;
import org.jooq.Field;
import org.jooq.Operator;
import org.jooq.Record1;
import org.jooq.Select;
import org.jooq.Table;
import org.jooq.impl.DSL;

/**
 * Filtering by a folder and all its subfolders, at any depth, given one folder id.
 *
 * <p>The criterion {@code testFolderIdWithSubfolders} replaces the list of every subfolder id
 * ({@code filter.in.testFolderId}), which the client had to build from the folder tree and which
 * makes the request URL too long for big trees. The subfolders are found on the server with a
 * recursive query:
 * <ul>
 *   <li>Test cases (Test Case Library, test cases of a Test Plan): over
 *   {@code tms_test_folder.parent_id}, inside the project.</li>
 *   <li>Executions of a Manual Launch: over the SUITE test items of the launch
 *   ({@code test_item.parent_id}), because a launch folder is a SUITE item and its id is the
 *   item id, as for {@code testFolderId}.</li>
 * </ul>
 * The filter resolver builds a plain {@code eq} condition; the list endpoints replace it with
 * {@link FolderSubtreeCondition} because the query needs the project or launch id.
 */
public final class TmsFolderSubtreeFilterSupport {

  private static final String FOLDER_SUBTREE = "tms_folder_subtree";
  private static final String SUBTREE_ID = "id";

  private TmsFolderSubtreeFilterSupport() {
  }

  /**
   * Replaces the {@code eq} condition of {@code testFolderIdWithSubfolders} of a test case filter
   * with a condition on the folder and all its subfolders in the project.
   *
   * @param filter    filter built from the request, may be {@code null}
   * @param projectId project of the folders
   * @return the filter to use; the same filter when it has no such condition
   */
  public static Filter withTestFolderSubtree(Filter filter, Long projectId) {
    return replace(filter, CRITERIA_TMS_TEST_CASE_FOLDER_ID_WITH_SUBFOLDERS,
        folderId -> new FolderSubtreeCondition(CRITERIA_TMS_TEST_CASE_FOLDER_ID_WITH_SUBFOLDERS,
            folderId, TMS_TEST_CASE.TEST_FOLDER_ID,
            testFolderSubtree(Objects.requireNonNull(projectId), folderId)));
  }

  /**
   * Replaces the {@code eq} condition of {@code testFolderIdWithSubfolders} of an execution filter
   * with a condition on the launch folder and all its subfolders in the launch.
   *
   * @param filter   filter built from the request, may be {@code null}
   * @param launchId launch of the folders
   * @return the filter to use; the same filter when it has no such condition
   */
  public static Filter withLaunchFolderSubtree(Filter filter, Long launchId) {
    return replace(filter, CRITERIA_TMS_TEST_CASE_EXECUTION_TEST_FOLDER_ID_WITH_SUBFOLDERS,
        folderId -> new FolderSubtreeCondition(
            CRITERIA_TMS_TEST_CASE_EXECUTION_TEST_FOLDER_ID_WITH_SUBFOLDERS, folderId,
            TEST_ITEM.PARENT_ID, launchFolderSubtree(Objects.requireNonNull(launchId), folderId)));
  }

  /**
   * Ids of the folder and of all its subfolders, at any depth. A folder of another project gives
   * no id.
   *
   * @param projectId project id
   * @param folderId  root folder id
   * @return subquery with one column of folder ids
   */
  public static Select<Record1<Long>> testFolderSubtree(long projectId, long folderId) {
    var root = TMS_TEST_FOLDER.as("tms_subtree_root");
    var child = TMS_TEST_FOLDER.as("tms_subtree_child");
    Table<?> subtree = DSL.table(DSL.name(FOLDER_SUBTREE));
    Field<Long> subtreeId = DSL.field(DSL.name(FOLDER_SUBTREE, SUBTREE_ID), Long.class);

    CommonTableExpression<Record1<Long>> cte = DSL.name(FOLDER_SUBTREE).fields(SUBTREE_ID).as(
        DSL.select(root.ID)
            .from(root)
            .where(root.ID.eq(folderId))
            .and(root.PROJECT_ID.eq(projectId))
            .union(DSL.select(child.ID)
                .from(child)
                .join(subtree).on(child.PARENT_ID.eq(subtreeId))
                .where(child.PROJECT_ID.eq(projectId))));
    return DSL.withRecursive(cte).select(cte.field(SUBTREE_ID, Long.class)).from(cte);
  }

  /**
   * Item ids of the launch folder (SUITE item) and of all its SUITE descendants in the launch. A
   * folder of another launch gives no id.
   *
   * @param launchId     launch id
   * @param folderItemId item id of the root launch folder
   * @return subquery with one column of item ids
   */
  public static Select<Record1<Long>> launchFolderSubtree(long launchId, long folderItemId) {
    var root = TEST_ITEM.as("tms_subtree_root_item");
    var child = TEST_ITEM.as("tms_subtree_child_item");
    Table<?> subtree = DSL.table(DSL.name(FOLDER_SUBTREE));
    Field<Long> subtreeId = DSL.field(DSL.name(FOLDER_SUBTREE, SUBTREE_ID), Long.class);

    CommonTableExpression<Record1<Long>> cte = DSL.name(FOLDER_SUBTREE).fields(SUBTREE_ID).as(
        DSL.select(root.ITEM_ID)
            .from(root)
            .where(root.ITEM_ID.eq(folderItemId))
            .and(root.LAUNCH_ID.eq(launchId))
            .and(root.TYPE.eq(JTestItemTypeEnum.SUITE))
            .union(DSL.select(child.ITEM_ID)
                .from(child)
                .join(subtree).on(child.PARENT_ID.eq(subtreeId))
                .where(child.LAUNCH_ID.eq(launchId))
                .and(child.TYPE.eq(JTestItemTypeEnum.SUITE))));
    return DSL.withRecursive(cte).select(cte.field(SUBTREE_ID, Long.class)).from(cte);
  }

  private static Filter replace(Filter filter, String criteria,
      LongFunction<FolderSubtreeCondition> toSubtree) {
    if (filter == null) {
      return null;
    }
    var changed = false;
    List<ConvertibleCondition> conditions = new ArrayList<>();
    for (var condition : filter.getFilterConditions()) {
      if (isPositiveEquals(condition, criteria)) {
        conditions.add(toSubtree.apply(parseId(((FilterCondition) condition).getValue())));
        changed = true;
      } else {
        conditions.add(condition);
      }
    }
    if (!changed) {
      return filter;
    }
    return filter.getId() == null
        ? new Filter(filter.getTarget().getClazz(), conditions)
        : new Filter(filter.getId(), filter.getTarget().getClazz(), conditions);
  }

  private static boolean isPositiveEquals(ConvertibleCondition condition, String criteria) {
    return condition instanceof FilterCondition fc
        && Objects.equals(criteria, fc.getSearchCriteria())
        && fc.getCondition() == Condition.EQUALS
        && !fc.isNegative();
  }

  private static long parseId(String value) {
    try {
      return Long.parseLong(value == null ? "" : value.trim());
    } catch (NumberFormatException e) {
      throw new ReportPortalException(ErrorType.INCORRECT_FILTER_PARAMETERS,
          "Folder id '" + value + "' is not a number");
    }
  }

  /**
   * The item of the outer query is in the folder or in one of its subfolders.
   */
  public static final class FolderSubtreeCondition implements ConvertibleCondition {

    private final String criteria;
    private final long folderId;
    private final Field<Long> folderField;
    private final Select<Record1<Long>> subtree;

    /**
     * @param criteria    filter criteria name
     * @param folderId    root folder id from the request
     * @param folderField folder id of the row of the outer query
     * @param subtree     ids of the folder and its subfolders
     */
    public FolderSubtreeCondition(String criteria, long folderId, Field<Long> folderField,
        Select<Record1<Long>> subtree) {
      this.criteria = Objects.requireNonNull(criteria);
      this.folderId = folderId;
      this.folderField = Objects.requireNonNull(folderField);
      this.subtree = Objects.requireNonNull(subtree);
    }

    public String getCriteria() {
      return criteria;
    }

    public long getFolderId() {
      return folderId;
    }

    @Override
    public Map<ConditionType, org.jooq.Condition> toCondition(FilterTarget filterTarget) {
      return Map.of(ConditionType.WHERE, folderField.in(subtree));
    }

    @Override
    public Operator getOperator() {
      return Operator.AND;
    }

    /**
     * The {@code eq} condition of the criteria. The query builder uses it only to collect the
     * criteria of the query; the criteria needs no join.
     */
    @Override
    public List<FilterCondition> getAllConditions() {
      return List.of(new FilterCondition(Condition.EQUALS, false, String.valueOf(folderId),
          criteria));
    }
  }
}
