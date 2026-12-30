/*
 * Copyright 2019 EPAM Systems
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

package com.epam.reportportal.base.infrastructure.persistence.dao;

import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.LogCriteriaConstant.CRITERIA_LOG_TIME;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.TestItemCriteriaConstant.CRITERIA_STATUS;
import static com.epam.reportportal.base.infrastructure.persistence.dao.constant.LogRepositoryConstants.ITEM;
import static com.epam.reportportal.base.infrastructure.persistence.dao.constant.LogRepositoryConstants.LOGS;
import static com.epam.reportportal.base.infrastructure.persistence.dao.constant.LogRepositoryConstants.LOG_LEVEL;
import static com.epam.reportportal.base.infrastructure.persistence.dao.constant.LogRepositoryConstants.PAGE_NUMBER;
import static com.epam.reportportal.base.infrastructure.persistence.dao.constant.LogRepositoryConstants.TIME;
import static com.epam.reportportal.base.infrastructure.persistence.dao.constant.LogRepositoryConstants.TYPE;
import static com.epam.reportportal.base.infrastructure.persistence.dao.constant.TestItemRepositoryConstants.NESTED;
import static com.epam.reportportal.base.infrastructure.persistence.dao.constant.WidgetRepositoryConstants.ID;
import static com.epam.reportportal.base.infrastructure.persistence.dao.util.JooqFieldNameTransformer.castToText;
import static com.epam.reportportal.base.infrastructure.persistence.dao.util.JooqFieldNameTransformer.fieldName;
import static com.epam.reportportal.base.infrastructure.persistence.dao.util.RecordMappers.ATTACHMENT_MAPPER;
import static com.epam.reportportal.base.infrastructure.persistence.dao.util.RecordMappers.INDEX_LOG_FETCHER;
import static com.epam.reportportal.base.infrastructure.persistence.dao.util.RecordMappers.LOG_MAPPER;
import static com.epam.reportportal.base.infrastructure.persistence.dao.util.RecordMappers.LOG_UNDER_MAPPER;
import static com.epam.reportportal.base.infrastructure.persistence.dao.util.RecordMappers.LOG_UNDER_RECORD_MAPPER;
import static com.epam.reportportal.base.infrastructure.persistence.dao.util.ResultFetchers.LOG_FETCHER;
import static com.epam.reportportal.base.infrastructure.persistence.dao.util.ResultFetchers.NESTED_ITEM_FETCHER;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.CLUSTERS;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.LOG;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JAttachment.ATTACHMENT;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JTestItem.TEST_ITEM;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JTestItemResults.TEST_ITEM_RESULTS;
import static java.util.stream.Collectors.toList;
import static org.jooq.impl.DSL.field;

import com.epam.reportportal.base.infrastructure.model.analyzer.IndexLog;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.QueryBuilder;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Queryable;
import com.epam.reportportal.base.infrastructure.persistence.dao.constant.LogRepositoryConstants;
import com.epam.reportportal.base.infrastructure.persistence.dao.util.QueryUtils;
import com.epam.reportportal.base.infrastructure.persistence.dao.util.TimestampUtils;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.LogLevel;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.NestedItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.NestedItemPage;
import com.epam.reportportal.base.infrastructure.persistence.entity.log.Log;
import com.epam.reportportal.base.infrastructure.persistence.jooq.enums.JStatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JTestItem;
import com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JTestItemResults;
import com.google.common.collect.Lists;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.jooq.CommonTableExpression;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.OrderField;
import org.jooq.Record;
import org.jooq.Record3;
import org.jooq.Record5;
import org.jooq.SelectConditionStep;
import org.jooq.SelectHavingStep;
import org.jooq.SelectOnConditionStep;
import org.jooq.SelectOrderByStep;
import org.jooq.SortField;
import org.jooq.SortOrder;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.stereotype.Repository;

/**
 * Implements {@link LogRepositoryCustom}.
 *
 * @author Pavel Bortnik
 */
@Repository
@RequiredArgsConstructor
public class LogRepositoryCustomImpl implements LogRepositoryCustom {

  public static final String ROOT_ITEM_ID = "root_id";

  private static final String PARENT_ITEM_TABLE = "parent";
  private static final String CHILD_ITEM_TABLE = "child";
  private static final String NUMBERED_ITEMS = "numbered_items";
  private static final String PARENT_ID = "parent_id";
  private static final String ROW_NUMBER = "row_number";

  private final DSLContext dsl;

  private Condition logLevelInStandardRange(int logLevel) {
    return LOG.LOG_LEVEL.greaterOrEqual(logLevel)
        .and(LOG.LOG_LEVEL.lessOrEqual(LogLevel.UNKNOWN_INT));
  }

  @Override
  public List<Log> findByTestItemId(Long itemId, int limit) {
    if (itemId == null || limit <= 0) {
      return new ArrayList<>();
    }

    return dsl.select()
        .from(LOG)
        .leftJoin(ATTACHMENT)
        .on(LOG.ATTACHMENT_ID.eq(ATTACHMENT.ID))
        .where(LOG.ITEM_ID.eq(itemId))
        .orderBy(LOG.LOG_TIME.asc())
        .limit(limit)
        .fetch()
        .map(r -> LOG_MAPPER.apply(r, ATTACHMENT_MAPPER));
  }

  @Override
  public List<Log> findByTestItemId(Long itemId) {
    if (itemId == null) {
      return new ArrayList<>();
    }

    return dsl.select()
        .from(LOG)
        .leftJoin(ATTACHMENT)
        .on(LOG.ATTACHMENT_ID.eq(ATTACHMENT.ID))
        .where(LOG.ITEM_ID.eq(itemId))
        .orderBy(LOG.LOG_TIME.asc())
        .fetch()
        .map(r -> LOG_MAPPER.apply(r, ATTACHMENT_MAPPER));
  }

  /**
   * @return {@link List} of {@link Log} without {@link Log#getAttachment()}
   */
  @Override
  public List<Log> findAllUnderTestItemByLaunchIdAndTestItemIdsAndLogLevelGte(Long launchId,
      List<Long> itemIds, int logLevel) {
    return buildLogsUnderItemsQuery(launchId, itemIds, false).and(
            logLevelInStandardRange(logLevel))
        .fetch()
        .map(LOG_UNDER_RECORD_MAPPER);
  }

  @Override
  public Map<Long, List<IndexLog>> findAllIndexUnderTestItemByLaunchIdAndTestItemIdsAndLogLevelGte(
      Long launchId, List<Long> itemIds, int logLevel) {
    Field<Long> dItemId = DSL.field(DSL.name("descendants", "item_id"), Long.class);
    Field<Long> dRootId = DSL.field(DSL.name("descendants", "root_id"), Long.class);
    CommonTableExpression<?> descendants = DSL.name("descendants")
        .fields("item_id", "root_id")
        .as(
            dsl.select(TEST_ITEM.ITEM_ID, TEST_ITEM.ITEM_ID)
                .from(TEST_ITEM)
                .where(TEST_ITEM.LAUNCH_ID.eq(launchId))
                .and(TEST_ITEM.ITEM_ID.eq(DSL.any(itemIds.toArray(new Long[0]))))
                .unionAll(
                    dsl.select(TEST_ITEM.ITEM_ID, dRootId)
                        .from(TEST_ITEM)
                        .join(DSL.table(DSL.name("descendants")))
                        .on(TEST_ITEM.PARENT_ID.eq(dItemId))
                )
        );

    Field<Long> ddItemId = DSL.field(DSL.name("distinct_descendants", "item_id"), Long.class);
    Field<Long> ddRootId = DSL.field(DSL.name("distinct_descendants", "root_id"), Long.class);
    Table<?> distinctDescendants = dsl.selectDistinct(dItemId, dRootId)
        .on(dItemId)
        .from(descendants)
        .asTable("distinct_descendants", "item_id", "root_id");

    return INDEX_LOG_FETCHER.apply(
        dsl.withRecursive(descendants)
            .select(LOG.ID, LOG.LOG_LEVEL, LOG.LOG_MESSAGE, LOG.LOG_TIME, ddRootId.as(ROOT_ITEM_ID), CLUSTERS.INDEX_ID)
            .from(distinctDescendants)
            .join(LOG)
            .on(LOG.ITEM_ID.eq(ddItemId)
                .and(LOG.LOG_LEVEL.greaterOrEqual(logLevel)))
            .leftJoin(CLUSTERS)
            .on(LOG.CLUSTER_ID.eq(CLUSTERS.ID))
            .fetch());
  }

  @Override
  public List<Log> findLatestUnderTestItemByLaunchIdAndTestItemIdsAndLogLevelGte(Long launchId,
      Long itemId, int logLevel, int limit) {
    return Lists.reverse(
        buildLogsUnderItemsQuery(launchId, Collections.singletonList(itemId), false).and(
                logLevelInStandardRange(logLevel)).orderBy(LOG.LOG_TIME.desc()).limit(limit).fetch()
            .map(LOG_UNDER_RECORD_MAPPER));
  }

  @Override
  public List<Log> findAllUnderTestItemByLaunchIdAndTestItemIdsWithLimit(Long launchId,
      List<Long> itemIds, int limit) {
    return buildLogsUnderItemsQuery(launchId, itemIds, true).limit(limit)
        .fetch()
        .map(r -> LOG_UNDER_MAPPER.apply(r, ATTACHMENT_MAPPER));

  }

  @Override
  public List<Long> findIdsByFilter(Queryable filter) {
    Set<String> fields = QueryUtils.collectJoinFields(filter);
    return dsl.select(fieldName(ID)).from(QueryBuilder.newBuilder(filter, fields).build())
        .fetchInto(Long.class);
  }

  @Override
  public List<Log> findAllWithAttachmentsByIds(Collection<Long> ids) {
    if (ids.isEmpty()) {
      return new ArrayList<>();
    }
    return dsl.select()
        .from(LOG)
        .leftJoin(ATTACHMENT)
        .on(LOG.ATTACHMENT_ID.eq(ATTACHMENT.ID))
        .where(LOG.ID.eq(DSL.any(ids.toArray(Long[]::new))))
        .fetch(r -> {
          Log log = LOG_MAPPER.apply(r, ATTACHMENT_MAPPER);
          log.setUuid(r.get(LOG.UUID));
          log.setClusterId(r.get(LOG.CLUSTER_ID));
          return log;
        });
  }

  @Override
  public List<LogPageEntry> findLogIdsWithPage(Queryable filter, Pageable pageable) {
    Set<String> fields = QueryUtils.collectJoinFields(filter);
    var baseSelect = QueryBuilder.newBuilder(filter, fields).build();

    List<OrderField<?>> orderFields = buildLogOrderFields(pageable);
    int pageSize = pageable.getPageSize();

    Table<?> baseTable = baseSelect.asTable("base_logs");

    Field<Integer> pageField = DSL.rowNumber()
        .over(DSL.orderBy(orderFields))
        .minus(1)
        .div(pageSize)
        .plus(1)
        .as(PAGE_NUMBER);

    List<Record3<Long, Integer, Integer>> rows = dsl
        .select(fieldName(baseTable.getName(), ID).cast(Long.class),
            pageField,
            LOG.LOG_LEVEL)
        .from(baseTable)
        .join(LOG)
        .on(fieldName(baseTable.getName(), ID).cast(Long.class).eq(LOG.ID))
        .orderBy(orderFields)
        .fetch();

    return rows.stream()
        .map(r -> new LogPageEntry(r.value1(), r.value2(), r.value3()))
        .toList();
  }


  @Override
  public List<Log> findByFilter(Queryable filter) {
    return LOG_FETCHER.apply(dsl.fetch(
        QueryBuilder.newBuilder(filter, QueryUtils.collectJoinFields(filter)).wrap().build()));
  }

  @Override
  public Page<Log> findByFilter(Queryable filter, Pageable pageable) {
    Set<String> joinFields = QueryUtils.collectJoinFields(filter, pageable.getSort());
    return PageableExecutionUtils.getPage(
        LOG_FETCHER.apply(dsl.fetch(QueryBuilder.newBuilder(filter, joinFields)
            .with(pageable)
            .wrap()
            .withWrapperSort(pageable.getSort())
            .build())), pageable,
        () -> dsl.fetchCount(QueryBuilder.newBuilder(filter, QueryUtils.collectJoinFields(filter))
            .withoutRedundantGrouping()
            .build()));
  }

  @Override
  public boolean hasLogsAddedLately(Duration period, Long launchId, StatusEnum... statuses) {
    List<JStatusEnum> jStatuses = Arrays.stream(statuses).map(it -> JStatusEnum.valueOf(it.name()))
        .collect(toList());
    return dsl.fetchExists(dsl.selectOne()
        .from(LOG)
        .join(TEST_ITEM)
        .on(LOG.ITEM_ID.eq(TEST_ITEM.ITEM_ID))
        .join(TEST_ITEM_RESULTS)
        .on(TEST_ITEM.ITEM_ID.eq(TEST_ITEM_RESULTS.RESULT_ID))
        .where(TEST_ITEM.LAUNCH_ID.eq(launchId))
        .and(TEST_ITEM_RESULTS.STATUS.in(jStatuses))
        .and(LOG.LOG_TIME.gt(TimestampUtils.getInstantBackFromNow(period)))
        .limit(1));
  }

  @Override
  public Page<NestedItem> findNestedItems(Long parentId, boolean excludeEmptySteps,
      boolean excludeLogs, Queryable filter,
      Pageable pageable) {

    SortField<Object> sorting = getNestedItemsSorting(pageable);
    Function<Field<Long>, Condition> parentCondition = field -> field.eq(parentId);

    // orderBy and limit change the select they are called on, so the count gets a select of its own
    return PageableExecutionUtils.getPage(
        NESTED_ITEM_FETCHER.apply(
            dsl.fetch(buildNestedItemsQuery(parentCondition, excludeEmptySteps, excludeLogs, filter).orderBy(
                    sorting,
                    field(ID).sort(sorting.getOrder())
                ).limit(pageable.getPageSize())
                .offset(QueryBuilder.retrieveOffsetAndApplyBoundaries(pageable)))),
        pageable,
        () -> dsl.fetchCount(buildNestedItemsQuery(parentCondition, excludeEmptySteps, excludeLogs, filter)));

  }

  @Override
  public Map<Long, List<NestedItemPage>> findNestedItemsWithErrorLogs(Collection<Long> parentIds,
      boolean excludeEmptySteps, Queryable filter, Pageable pageable) {
    return findNestedItemsWithPages(parentIds, excludeEmptySteps, filter, pageable,
        fieldName(NUMBERED_ITEMS, LOG_LEVEL).cast(Integer.class).between(LogLevel.ERROR_INT, LogLevel.UNKNOWN_INT));
  }

  @Override
  public Map<Long, List<NestedItemPage>> findNestedItemsWithLogs(Collection<Long> parentIds,
      boolean excludeEmptySteps, Queryable filter, Pageable pageable, Collection<Long> logIds) {
    return findNestedItemsWithPages(parentIds, excludeEmptySteps, filter, pageable,
        fieldName(NUMBERED_ITEMS, ID).cast(Long.class).eq(DSL.any(logIds.toArray(Long[]::new))));
  }

  @Override
  public Set<Long> findFirstPageLogIds(Collection<Long> parentIds, boolean excludeEmptySteps, Queryable filter,
      Pageable pageable) {
    Table<?> numberedItems = numberNestedItems(parentIds, excludeEmptySteps, filter, pageable);
    return dsl.select(fieldName(NUMBERED_ITEMS, ID))
        .from(numberedItems)
        .where(fieldName(NUMBERED_ITEMS, TYPE).cast(String.class).eq(LogRepositoryConstants.LOG))
        .and(fieldName(NUMBERED_ITEMS, PAGE_NUMBER).cast(Integer.class).eq(1))
        .fetchSet(row -> row.get(0, Long.class));
  }

  private Map<Long, List<NestedItemPage>> findNestedItemsWithPages(Collection<Long> parentIds,
      boolean excludeEmptySteps, Queryable filter, Pageable pageable, Condition logCondition) {
    Table<?> numberedItems = numberNestedItems(parentIds, excludeEmptySteps, filter, pageable);
    Map<Long, List<NestedItemPage>> itemsByParent = new HashMap<>();
    dsl.select()
        .from(numberedItems)
        .where(fieldName(NUMBERED_ITEMS, TYPE).cast(String.class).eq(ITEM).or(logCondition))
        .orderBy(fieldName(NUMBERED_ITEMS, ROW_NUMBER))
        .forEach(row -> itemsByParent.computeIfAbsent(row.get(PARENT_ID, Long.class), key -> new ArrayList<>())
            .add(new NestedItemPage(row.get(ID, Long.class),
                row.get(TYPE, String.class),
                row.get(LOG_LEVEL, Integer.class),
                row.get(PAGE_NUMBER, Integer.class)
            )));
    return itemsByParent;
  }

  /**
   * Numbers the nested steps and logs of each parent item, before any of them is left out of the result.
   */
  private Table<?> numberNestedItems(Collection<Long> parentIds, boolean excludeEmptySteps, Queryable filter,
      Pageable pageable) {
    Table<?> items = buildNestedItemsQuery(field -> field.eq(DSL.any(parentIds.toArray(Long[]::new))),
        excludeEmptySteps, false, filter).asTable("items");
    SortField<Object> sorting = getNestedItemsSorting(pageable);
    Field<Integer> rowNumber = DSL.rowNumber().over(DSL.partitionBy(fieldName(PARENT_ID))
        .orderBy(sorting, field(ID).sort(sorting.getOrder())));

    return dsl.select(fieldName(ID),
            fieldName(TYPE),
            fieldName(LOG_LEVEL),
            fieldName(PARENT_ID),
            rowNumber.as(ROW_NUMBER),
            rowNumber.minus(1).div(pageable.getPageSize()).plus(1).as(PAGE_NUMBER))
        .from(items)
        .asTable(NUMBERED_ITEMS);
  }

  private SortField<Object> getNestedItemsSorting(Pageable pageable) {
    return pageable.getSort()
        .stream()
        .filter(order -> CRITERIA_LOG_TIME.equals(order.getProperty()))
        .findFirst()
        .filter(order -> !order.isAscending())
        .map(order -> field(TIME).sort(SortOrder.DESC))
        .orElseGet(() -> field(TIME).sort(SortOrder.ASC));
  }

  private SelectOrderByStep<Record5<Long, Instant, String, Integer, Long>> buildNestedItemsQuery(
      Function<Field<Long>, Condition> parentCondition, boolean excludeEmptySteps, boolean excludeLogs,
      Queryable filter) {
    SelectOrderByStep<Record5<Long, Instant, String, Integer, Long>> selectQuery = buildNestedStepQuery(
        parentCondition, excludeEmptySteps, filter);
    return excludeLogs ? selectQuery : selectQuery.unionAll(buildNestedLogQuery(parentCondition, filter));
  }

  @Override
  public List<String> findMessagesByLaunchIdAndItemIdAndPathAndLevelGte(Long launchId, Long itemId,
      String path, Integer level) {
    return dsl.select(LOG.LOG_MESSAGE)
        .from(LOG)
        .join(TEST_ITEM)
        .on(LOG.ITEM_ID.eq(TEST_ITEM.ITEM_ID))
        .where(logLevelInStandardRange(level)
            .and(TEST_ITEM.LAUNCH_ID.eq(launchId))
            .and(TEST_ITEM.ITEM_ID.eq(itemId)
                .or(TEST_ITEM.HAS_STATS.eq(false)
                    .and(castToText(fieldName(TEST_ITEM.getName(), TEST_ITEM.PATH.getName())).eq(path)
                        .or(castToText(fieldName(TEST_ITEM.getName(), TEST_ITEM.PATH.getName())).like(path + ".%"))
                    ))))
        .fetch(LOG.LOG_MESSAGE);
  }

  @Override
  public int deleteByProjectId(Long projectId) {
    return dsl.deleteFrom(LOG).where(LOG.PROJECT_ID.eq(projectId)).execute();
  }


  private List<OrderField<?>> buildLogOrderFields(Pageable pageable) {
    Sort sort = pageable.getSort();

    SortField<?> logTimeOrder = sort.stream()
        .filter(order -> CRITERIA_LOG_TIME.equals(order.getProperty()))
        .findFirst()
        .filter(order -> !order.isAscending())
        .map(order -> LOG.LOG_TIME.sort(SortOrder.DESC))
        .orElse(LOG.LOG_TIME.sort(SortOrder.ASC));

    return List.of(
        logTimeOrder,
        LOG.ID.sort(SortOrder.ASC)
    );
  }


  private SelectConditionStep<? extends Record> buildLogsUnderItemsQuery(Long launchId,
      List<Long> itemIds, boolean includeAttachments) {

    JTestItem parentItemTable = TEST_ITEM.as(PARENT_ITEM_TABLE);
    JTestItem childItemTable = TEST_ITEM.as(CHILD_ITEM_TABLE);

    List<Field<?>> selectFields = Lists.newArrayList(LOG.ID,
        LOG.LOG_LEVEL,
        LOG.LOG_MESSAGE,
        LOG.LOG_TIME,
        parentItemTable.ITEM_ID.as(ROOT_ITEM_ID),
        LOG.LAUNCH_ID,
        LOG.LAST_MODIFIED,
        LOG.PROJECT_ID,
        LOG.CLUSTER_ID
    );

    if (includeAttachments) {
      Collections.addAll(selectFields, ATTACHMENT.fields());
    }

    SelectOnConditionStep<Record> logsSelect = dsl.selectDistinct(selectFields)
        .on(LOG.ID, LOG.LOG_TIME)
        .from(LOG)
        .join(childItemTable)
        .on(LOG.ITEM_ID.eq(childItemTable.ITEM_ID))
        .join(parentItemTable)
        .on(castToText(fieldName(childItemTable.getName(), TEST_ITEM.PATH.getName()))
            .eq(castToText(fieldName(parentItemTable.getName(), TEST_ITEM.PATH.getName())))
            .or(castToText(fieldName(childItemTable.getName(), TEST_ITEM.PATH.getName()))
                .like(castToText(fieldName(parentItemTable.getName(), TEST_ITEM.PATH.getName())).concat(".%")))
        );

    if (includeAttachments) {
      logsSelect = logsSelect.leftJoin(ATTACHMENT).on(LOG.ATTACHMENT_ID.eq(ATTACHMENT.ID));
    }

    return logsSelect.where(childItemTable.LAUNCH_ID.eq(launchId))
        .and(parentItemTable.LAUNCH_ID.eq(launchId))
        .and(parentItemTable.ITEM_ID.eq(DSL.any(itemIds.toArray(new Long[0]))));
  }

  private SelectHavingStep<Record5<Long, Instant, String, Integer, Long>> buildNestedStepQuery(
      Function<Field<Long>, Condition> parentCondition, boolean excludeEmptySteps,
      Queryable filter) {
    // the filter of the logs may join these tables too, so the step has its own aliases
    JTestItem step = TEST_ITEM.as("step");
    JTestItemResults stepResults = TEST_ITEM_RESULTS.as("step_results");

    SelectConditionStep<Record5<Long, Instant, String, Integer, Long>> nestedStepSelect = dsl.select(
            step.ITEM_ID.as(ID),
            step.START_TIME.as(TIME),
            DSL.val(ITEM).as(TYPE),
            DSL.val(0).as(LOG_LEVEL),
            step.PARENT_ID.as(PARENT_ID)
        )
        .from(step)
        .join(stepResults)
        .on(step.ITEM_ID.eq(stepResults.RESULT_ID))
        .where(parentCondition.apply(step.PARENT_ID))
        .and(step.HAS_STATS.isFalse());

    filter.getFilterConditions()
        .stream()
        .flatMap(condition -> condition.getAllConditions().stream())
        .filter(c -> CRITERIA_STATUS.equals(c.getSearchCriteria()))
        .findFirst()
        .map(c -> Stream.of(c.getValue().split(",")).filter(StatusEnum::isPresent)
            .map(JStatusEnum::valueOf).collect(toList()))
        .map(stepResults.STATUS::in)
        .ifPresent(nestedStepSelect::and);

    if (excludeEmptySteps) {
      // the same rule as for the flag hasContent of a nested step
      JTestItem nested = TEST_ITEM.as(NESTED);
      nestedStepSelect.and(DSL.exists(QueryBuilder.newBuilder(filter, QueryUtils.collectJoinFields(filter))
              .addCondition(LOG.ITEM_ID.eq(step.ITEM_ID))
              .withoutRedundantGrouping()
              .build())
          .orExists(dsl.selectOne().from(nested)
              .where(nested.PARENT_ID.eq(step.ITEM_ID).and(nested.HAS_STATS.isFalse()))));
    }

    return nestedStepSelect.groupBy(step.ITEM_ID);
  }

  private SelectOnConditionStep<Record5<Long, Instant, String, Integer, Long>> buildNestedLogQuery(
      Function<Field<Long>, Condition> parentCondition, Queryable filter) {

    Queryable logFilter = filter.getFilterConditions()
        .stream()
        .flatMap(condition -> condition.getAllConditions().stream())
        .filter(condition -> CRITERIA_STATUS.equalsIgnoreCase(condition.getSearchCriteria()))
        .findAny()
        .map(condition -> (Queryable) new Filter(filter.getTarget().getClazz(),
            filter.getFilterConditions()
                .stream()
                .flatMap(simpleCondition -> simpleCondition.getAllConditions().stream())
                .filter(filterCondition -> !condition.getSearchCriteria()
                    .equalsIgnoreCase(filterCondition.getSearchCriteria()))
                .collect(toList())
        ))
        .orElse(filter);

    QueryBuilder queryBuilder = QueryBuilder.newBuilder(logFilter,
        QueryUtils.collectJoinFields(logFilter));

    return dsl.with(LOGS)
        .as(queryBuilder.addCondition(parentCondition.apply(LOG.ITEM_ID)).build())
        .select(LOG.ID.as(ID), LOG.LOG_TIME.as(TIME), DSL.val(LogRepositoryConstants.LOG).as(TYPE),
            LOG.LOG_LEVEL, LOG.ITEM_ID.as(PARENT_ID))
        .from(LOG)
        .join(LOGS)
        .on(fieldName(LOGS, ID).cast(Long.class).eq(LOG.ID));
  }
}
