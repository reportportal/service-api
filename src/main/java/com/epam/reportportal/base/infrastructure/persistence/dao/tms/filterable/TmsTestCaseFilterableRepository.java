package com.epam.reportportal.base.infrastructure.persistence.dao.tms.filterable;

import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.GeneralCriteriaConstant.CRITERIA_PROJECT_ID;
import static com.epam.reportportal.base.infrastructure.persistence.dao.util.ResultFetchers.TMS_TEST_CASE_FETCHER;

import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.ConvertibleCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.QueryBuilder;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Queryable;
import com.epam.reportportal.base.infrastructure.persistence.dao.FilterableRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCase;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.jooq.DSLContext;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.stereotype.Repository;

@Repository
public class TmsTestCaseFilterableRepository implements FilterableRepository<TmsTestCase> {

  private final DSLContext dsl;

  public TmsTestCaseFilterableRepository(DSLContext dsl) {
    this.dsl = dsl;
  }

  @Override
  public List<TmsTestCase> findByFilter(Queryable filter) {
    Set<String> fields = filter.getFilterConditions()
        .stream()
        .map(ConvertibleCondition::getAllConditions)
        .flatMap(Collection::stream)
        .map(FilterCondition::getSearchCriteria)
        .collect(Collectors.toSet());

    return TMS_TEST_CASE_FETCHER.apply(
        dsl.fetch(QueryBuilder.newBuilder(filter, fields).wrap().build()));
  }

  @Override
  public Page<TmsTestCase> findByFilter(Queryable filter, Pageable pageable) {
    Set<String> fields = filter.getFilterConditions()
        .stream()
        .map(ConvertibleCondition::getAllConditions)
        .flatMap(Collection::stream)
        .map(FilterCondition::getSearchCriteria)
        .collect(Collectors.toSet());

    fields.addAll(pageable.getSort().get()
        .map(Sort.Order::getProperty)
        .collect(Collectors.toSet()));

    return PageableExecutionUtils.getPage(
        TMS_TEST_CASE_FETCHER.apply(
            dsl.fetch(QueryBuilder.newBuilder(filter, fields)
                .with(pageable)
                .wrap()
                .withWrapperSort(pageable.getSort())
                .build())),
        pageable,
        () -> dsl.fetchCount(QueryBuilder.newBuilder(filter, fields).build()));
  }

  public Page<Long> findIdsByFilter(Filter filter, Pageable pageable) {
    Set<String> fields = filter.getFilterConditions()
        .stream()
        .map(ConvertibleCondition::getAllConditions)
        .flatMap(Collection::stream)
        .map(FilterCondition::getSearchCriteria)
        .collect(Collectors.toSet());

    fields.addAll(pageable.getSort().get()
        .map(Sort.Order::getProperty)
        .collect(Collectors.toSet()));

    var query = QueryBuilder.newBuilder(filter, fields)
        .with(pageable)
        .build();

    return PageableExecutionUtils.getPage(
        dsl.fetch(query).map(r -> r.get(0, Long.class)),
        pageable,
        () -> dsl.fetchCount(QueryBuilder.newBuilder(filter, fields).build()));
  }

  public Page<Long> findIdsByProjectIdAndFilter(long projectId, Filter filter, Pageable pageable) {
    filter.withCondition(new FilterCondition(Condition.EQUALS,
        false,
        String.valueOf(projectId),
        CRITERIA_PROJECT_ID
    ));
   return findIdsByFilter(filter, pageable);
  }

  /**
   * Finds the IDs of the test cases of a project that match a filter, without paging. At most
   * {@code limit} IDs are loaded, so a caller that checks a maximum can load one more than it.
   *
   * @param projectId project of the test cases
   * @param filter    filter of the test cases
   * @param limit     maximum number of IDs to load
   * @return the IDs, in no particular order
   */
  public List<Long> findIdsByProjectIdAndFilter(long projectId, Filter filter, int limit) {
    filter.withCondition(new FilterCondition(Condition.EQUALS, false, String.valueOf(projectId),
        CRITERIA_PROJECT_ID));
    Set<String> fields = filter.getFilterConditions()
        .stream()
        .map(ConvertibleCondition::getAllConditions)
        .flatMap(Collection::stream)
        .map(FilterCondition::getSearchCriteria)
        .collect(Collectors.toSet());
    return dsl.fetch(QueryBuilder.newBuilder(filter, fields).with(limit).build())
        .map(r -> r.get(0, Long.class));
  }
}