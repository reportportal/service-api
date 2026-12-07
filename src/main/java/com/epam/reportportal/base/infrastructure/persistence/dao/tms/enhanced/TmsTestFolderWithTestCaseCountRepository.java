package com.epam.reportportal.base.infrastructure.persistence.dao.tms.enhanced;

import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestFolderCriteriaConstant.CRITERIA_TMS_TEST_FOLDER_PROJECT_ID;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestFolderCriteriaConstant.CRITERIA_TMS_TEST_FOLDER_TEST_CASE_ATTRIBUTES;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestFolderCriteriaConstant.CRITERIA_TMS_TEST_FOLDER_TEST_CASE_ATTRIBUTE_KEY;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestFolderCriteriaConstant.CRITERIA_TMS_TEST_FOLDER_TEST_CASE_NAME;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestFolderCriteriaConstant.CRITERIA_TMS_TEST_FOLDER_TEST_CASE_PRIORITY;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestFolderCriteriaConstant.CRITERIA_TMS_TEST_FOLDER_TEST_CASE_REQUIREMENT;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestFolderCriteriaConstant.CRITERIA_TMS_TEST_FOLDER_TEST_PLAN_ID;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_ATTRIBUTE;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_CASE;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_CASE_ATTRIBUTE;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_FOLDER;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_PLAN;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_PLAN_TEST_CASE;

import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterCondition;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.filterable.TmsTestFolderFilterableRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.util.TmsContentSearchFilterSupport;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.util.TmsRequirementFilterSupport;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestFolder;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestFolderWithCountOfTestCases;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class TmsTestFolderWithTestCaseCountRepository {

  private final DSLContext dsl;
  private final TmsTestFolderFilterableRepository filterableRepository;

  public Page<TmsTestFolderWithCountOfTestCases> findAllByProjectIdAndFilterWithCountOfTestCases(
      long projectId, Filter filter, Pageable pageable) {

    var testPlanId = extractTestPlanId(filter);
    if (testPlanId != null && !isTestPlanInProject(testPlanId, projectId)) {
      // A test plan of another project has no test cases of this project
      return new PageImpl<>(List.of(), pageable, 0);
    }

    var excludedTestPlanIds = extractExcludedTestPlanIds(filter);
    var enhancedFilter = enhanceFilterWithProjectId(filter, projectId);

    var folders = excludedTestPlanIds.isEmpty()
        ? filterableRepository.findByFilter(enhancedFilter, pageable)
        : filterableRepository.findByFilter(enhancedFilter, pageable,
            noTestCaseInTestPlans(excludedTestPlanIds));
    var testCaseFilterParams = extractTestCaseFilterParams(filter);
    var contentSearchConditions = TmsContentSearchFilterSupport.folderTestCaseConditions(filter);

    var result = folders
        .getContent()
        .stream()
        .map(folder -> {
          var testCasesCount = getTestCasesCount(projectId, folder.getId(), testPlanId,
              testCaseFilterParams, contentSearchConditions);
          return new TmsTestFolderWithCountOfTestCases(folder, testCasesCount);
        })
        .filter(testFolder ->
            (testCaseFilterParams == null && contentSearchConditions.isEmpty())
                || testFolder.getCountOfTestCases() != 0L
        )
        .collect(Collectors.toList());

    return new PageImpl<>(result, pageable, folders.getTotalElements());
  }

  private Filter enhanceFilterWithProjectId(Filter originalFilter, long projectId) {
    // The project always comes from the path: a caller-supplied projectId criterion is dropped
    // A plan exclusion is applied separately (see noTestCaseInTestPlans), not through the join
    var conditions = new ArrayList<>(originalFilter.getFilterConditions()
        .stream()
        .filter(condition -> !(condition instanceof FilterCondition fc
            && (CRITERIA_TMS_TEST_FOLDER_PROJECT_ID.equals(fc.getSearchCriteria())
            || isTestPlanExclusion(fc))))
        .toList());

    conditions.add(new FilterCondition(
        Condition.EQUALS,
        false,
        String.valueOf(projectId),
        CRITERIA_TMS_TEST_FOLDER_PROJECT_ID
    ));

    return new Filter(TmsTestFolder.class, conditions);
  }

  private boolean isTestPlanInProject(long testPlanId, long projectId) {
    return dsl.fetchExists(
        dsl.selectOne()
            .from(TMS_TEST_PLAN)
            .where(TMS_TEST_PLAN.ID.eq(testPlanId))
            .and(TMS_TEST_PLAN.PROJECT_ID.eq(projectId))
    );
  }

  // Only a positive "eq" pins the plan; an exclusion such as "ne" keeps the project's folders
  private Long extractTestPlanId(Filter filter) {
    return filter
        .getFilterConditions()
        .stream()
        .filter(condition -> condition instanceof FilterCondition)
        .map(condition -> (FilterCondition) condition)
        .filter(fc -> CRITERIA_TMS_TEST_FOLDER_TEST_PLAN_ID.equals(fc.getSearchCriteria()))
        .filter(fc -> fc.getCondition() == Condition.EQUALS && !fc.isNegative())
        .findFirst()
        .map(fc -> Long.valueOf(fc.getValue()))
        .orElse(null);
  }

  private static boolean isTestPlanExclusion(FilterCondition fc) {
    return CRITERIA_TMS_TEST_FOLDER_TEST_PLAN_ID.equals(fc.getSearchCriteria())
        && (fc.getCondition() == Condition.NOT_EQUALS) != fc.isNegative();
  }

  private List<Long> extractExcludedTestPlanIds(Filter filter) {
    return filter
        .getFilterConditions()
        .stream()
        .filter(condition -> condition instanceof FilterCondition)
        .map(condition -> (FilterCondition) condition)
        .filter(TmsTestFolderWithTestCaseCountRepository::isTestPlanExclusion)
        .map(fc -> Long.valueOf(fc.getValue()))
        .toList();
  }

  /**
   * "Not in plan X" means the folder holds no test case of plan X. Through the plan-membership
   * join a "ne" would drop folders without planned cases and keep folders with cases in X and in
   * another plan.
   */
  private static org.jooq.Condition noTestCaseInTestPlans(List<Long> testPlanIds) {
    return DSL.notExists(
        DSL.selectOne()
            .from(TMS_TEST_CASE)
            .join(TMS_TEST_PLAN_TEST_CASE)
            .on(TMS_TEST_PLAN_TEST_CASE.TEST_CASE_ID.eq(TMS_TEST_CASE.ID))
            .where(TMS_TEST_CASE.TEST_FOLDER_ID.eq(TMS_TEST_FOLDER.ID))
            .and(TMS_TEST_PLAN_TEST_CASE.TEST_PLAN_ID.in(testPlanIds)));
  }

  private TestCaseFilterParams extractTestCaseFilterParams(Filter filter) {
    String name = null;
    Condition nameCondition = null;
    String priority = null;
    Condition priorityCondition = null;
    List<Long> attributes = null;
    Condition attributesCondition = null;
    List<String> attributeKeys = null;
    Condition attributeKeysCondition = null;
    var requirements = TmsRequirementFilterSupport.extractValues(filter,
        CRITERIA_TMS_TEST_FOLDER_TEST_CASE_REQUIREMENT);
    var excludedRequirements = TmsRequirementFilterSupport.extractNegatedValues(filter,
        CRITERIA_TMS_TEST_FOLDER_TEST_CASE_REQUIREMENT);

    for (var condition : filter.getFilterConditions()) {
      if (condition instanceof FilterCondition fc) {
        // "contains" on the name, also negated, is in TmsContentSearchFilterSupport
        if (CRITERIA_TMS_TEST_FOLDER_TEST_CASE_NAME.equals(fc.getSearchCriteria())
            && fc.getCondition() != Condition.CONTAINS) {
          name = fc.getValue();
          nameCondition = fc.getCondition();
        } else if (CRITERIA_TMS_TEST_FOLDER_TEST_CASE_PRIORITY.equals(fc.getSearchCriteria())) {
          priority = fc.getValue();
          priorityCondition = fc.getCondition();
        } else if (CRITERIA_TMS_TEST_FOLDER_TEST_CASE_ATTRIBUTES.equals(fc.getSearchCriteria())) {
          if (fc.getValue() != null && !fc.getValue().isEmpty()) {
            attributes = Arrays.stream(fc.getValue().split(","))
                .map(String::trim)
                .map(Long::valueOf)
                .collect(Collectors.toList());
            attributesCondition = fc.getCondition();
          }
        } else if (CRITERIA_TMS_TEST_FOLDER_TEST_CASE_ATTRIBUTE_KEY.equals(fc.getSearchCriteria())) {
          // New logic for Attribute Keys
          if (fc.getValue() != null && !fc.getValue().isEmpty()) {
            attributeKeys = Arrays.stream(fc.getValue().split(","))
                .map(String::trim)
                .toList();
            attributeKeysCondition = fc.getCondition();
          }
        }
      }
    }
    if ((name != null && nameCondition != null)
        || (priority != null && priorityCondition != null)
        || (attributes != null && attributesCondition != null)
        || (attributeKeys != null && attributeKeysCondition != null)
        || !requirements.isEmpty()
        || !excludedRequirements.isEmpty()) {
      return new TestCaseFilterParams(
          name, nameCondition,
          priority, priorityCondition,
          attributes, attributesCondition,
          attributeKeys, attributeKeysCondition,
          requirements,
          excludedRequirements
      );
    } else {
      return null;
    }
  }

  private long getTestCasesCount(long projectId, Long folderId, Long testPlanId,
      TestCaseFilterParams testCaseFilterParams,
      List<org.jooq.Condition> contentSearchConditions) {
    var query = dsl
        .selectCount()
        .from(TMS_TEST_CASE)
        .where(TMS_TEST_CASE.TEST_FOLDER_ID.eq(folderId))
        .and(TMS_TEST_CASE.PROJECT_ID.eq(projectId))
        .and(DSL.and(contentSearchConditions));

    if (testPlanId != null) {
      query = query.and(DSL.exists(
          dsl.selectOne()
              .from(TMS_TEST_PLAN_TEST_CASE)
              .where(TMS_TEST_PLAN_TEST_CASE.TEST_CASE_ID.eq(TMS_TEST_CASE.ID))
              .and(TMS_TEST_PLAN_TEST_CASE.TEST_PLAN_ID.eq(testPlanId))
      ));
    }

    if (testCaseFilterParams != null) {
      if (testCaseFilterParams.name() != null) {
        if (testCaseFilterParams.nameCondition() == Condition.CONTAINS) {
          query = query.and(TMS_TEST_CASE.NAME.containsIgnoreCase(testCaseFilterParams.name()));
        } else if (testCaseFilterParams.nameCondition() == Condition.EQUALS) {
          query = query.and(TMS_TEST_CASE.NAME.eq(testCaseFilterParams.name()));
        }
      }
      if (testCaseFilterParams.priority() != null) {
        if (testCaseFilterParams.priorityCondition() == Condition.EQUALS) {
          query = query.and(TMS_TEST_CASE.PRIORITY.eq(testCaseFilterParams.priority()));
        } else if (testCaseFilterParams.priorityCondition() == Condition.IN) {
          query = query.and(TMS_TEST_CASE.PRIORITY.in(testCaseFilterParams.priority().split(",")));
        }
      }
      if (testCaseFilterParams.attributes() != null && !testCaseFilterParams.attributes().isEmpty()) {
        if (testCaseFilterParams.attributesCondition() == Condition.HAS) {
          query = query.and(TMS_TEST_CASE.ID.in(
              dsl.select(TMS_TEST_CASE_ATTRIBUTE.TEST_CASE_ID)
                  .from(TMS_TEST_CASE_ATTRIBUTE)
                  .groupBy(TMS_TEST_CASE_ATTRIBUTE.TEST_CASE_ID)
                  .having(DSL.condition("array_agg(distinct {0}) @> {1}",
                      TMS_TEST_CASE_ATTRIBUTE.ATTRIBUTE_ID,
                      DSL.val(testCaseFilterParams.attributes().toArray(new Long[0]))))
          ));
        } else if (testCaseFilterParams.attributesCondition() == Condition.ANY) {
          query = query.and(DSL.exists(
              dsl.selectOne()
                  .from(TMS_TEST_CASE_ATTRIBUTE)
                  .where(TMS_TEST_CASE_ATTRIBUTE.TEST_CASE_ID.eq(TMS_TEST_CASE.ID))
                  .and(TMS_TEST_CASE_ATTRIBUTE.ATTRIBUTE_ID.in(testCaseFilterParams.attributes()))
          ));
        }
      }
      if (testCaseFilterParams.attributeKeys() != null && !testCaseFilterParams.attributeKeys().isEmpty()) {
        // Logic: Find Test Cases that have attributes matching the provided keys
        org.jooq.Condition keyCondition = null;

        if (testCaseFilterParams.attributeKeysCondition() == Condition.IN
            || testCaseFilterParams.attributeKeysCondition() == Condition.ANY) {
          keyCondition = TMS_ATTRIBUTE.KEY.in(testCaseFilterParams.attributeKeys());
        } else if (testCaseFilterParams.attributeKeysCondition() == Condition.EQUALS) {
          // Take first if multiple provided, or exact match
          keyCondition = TMS_ATTRIBUTE.KEY.eq(testCaseFilterParams.attributeKeys().getFirst());
        } else if (testCaseFilterParams.attributeKeysCondition() == Condition.HAS) {
          // If "HAS", we use IN logic here because checking for presence of ALL string keys
          // via array_agg on joined table is expensive/complex.
          // Usually 'HAS' for strings behaves like 'IN' (contains any).
          keyCondition = TMS_ATTRIBUTE.KEY.in(testCaseFilterParams.attributeKeys());
        }

        if (keyCondition != null) {
          query = query.and(DSL.exists(
              dsl.selectOne()
                  .from(TMS_TEST_CASE_ATTRIBUTE)
                  .join(TMS_ATTRIBUTE).on(TMS_TEST_CASE_ATTRIBUTE.ATTRIBUTE_ID.eq(TMS_ATTRIBUTE.ID))
                  .where(TMS_TEST_CASE_ATTRIBUTE.TEST_CASE_ID.eq(TMS_TEST_CASE.ID))
                  .and(keyCondition)
          ));
        }
      }
    }

    if (testCaseFilterParams != null && !testCaseFilterParams.requirements().isEmpty()) {
      query = query.and(TmsRequirementFilterSupport.anyRequirementContains(TMS_TEST_CASE.ID,
          testCaseFilterParams.requirements()));
    }
    if (testCaseFilterParams != null && !testCaseFilterParams.excludedRequirements().isEmpty()) {
      query = query.andNot(TmsRequirementFilterSupport.anyRequirementContains(TMS_TEST_CASE.ID,
          testCaseFilterParams.excludedRequirements()));
    }

    return query.fetchOne(0, Long.class);
  }

  private record TestCaseFilterParams(
      String name,
      Condition nameCondition,
      String priority,
      Condition priorityCondition,
      List<Long> attributes,
      Condition attributesCondition,
      List<String> attributeKeys,
      Condition attributeKeysCondition,
      List<String> requirements,
      List<String> excludedRequirements
  ) {

  }
}
