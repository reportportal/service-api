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

package com.epam.reportportal.base.core.tms.dto.batch;

import static org.assertj.core.api.Assertions.assertThat;

import com.epam.reportportal.base.core.tms.dto.CreateTmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.CreateTmsTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.GetAttributesByTestCaseIdsRQ;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * The batch requests on test cases take test case IDs or a "select all" selection.
 */
class TmsBatchSelectionValidationTest {

  private static final List<Long> IDS = List.of(1L);

  private static ValidatorFactory factory;
  private static Validator validator;

  @BeforeAll
  static void setUp() {
    factory = Validation.buildDefaultValidatorFactory();
    validator = factory.getValidator();
  }

  @AfterAll
  static void tearDown() {
    factory.close();
  }

  private static TmsBatchSelectionRQ selectAll(boolean selectAll) {
    return TmsBatchSelectionRQ.builder().selectAll(selectAll).build();
  }

  private static Set<String> violations(Object request) {
    return validator.validate(request).stream()
        .map(ConstraintViolation::getMessage)
        .collect(Collectors.toSet());
  }

  /**
   * Builds a valid request of each type from test case IDs and a selection.
   */
  static Stream<Arguments> idsOrSelectionRequests() {
    return Stream.of(
        Arguments.of("delete", (BiFunction<List<Long>, TmsBatchSelectionRQ, Object>)
            (ids, selection) -> BatchDeleteTestCasesRQ.builder().testCaseIds(ids)
                .selection(selection).build()),
        Arguments.of("patch", (BiFunction<List<Long>, TmsBatchSelectionRQ, Object>)
            (ids, selection) -> BatchPatchTestCasesRQ.builder().testCaseIds(ids)
                .selection(selection).priority("HIGH").build()),
        Arguments.of("tags", (BiFunction<List<Long>, TmsBatchSelectionRQ, Object>)
            (ids, selection) -> BatchPatchTestCaseAttributesRQ.builder().testCaseIds(ids)
                .selection(selection).attributeKeysToAdd(Set.of("smoke")).build()),
        Arguments.of("duplicate", (BiFunction<List<Long>, TmsBatchSelectionRQ, Object>)
            (ids, selection) -> BatchDuplicateTestCasesRQ.builder().testCaseIds(ids)
                .selection(selection).testFolderId(2L).build()),
        Arguments.of("get tags", (BiFunction<List<Long>, TmsBatchSelectionRQ, Object>)
            (ids, selection) -> GetAttributesByTestCaseIdsRQ.builder().testCaseIds(ids)
                .selection(selection).build()),
        Arguments.of("remove from test plan", (BiFunction<List<Long>, TmsBatchSelectionRQ, Object>)
            (ids, selection) -> BatchRemoveTestCasesFromPlanRQ.builder().testCaseIds(ids)
                .selection(selection).build()));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("idsOrSelectionRequests")
  void idsOrSelectionShouldTakeExactlyOneOfThem(String request,
      BiFunction<List<Long>, TmsBatchSelectionRQ, Object> build) {
    var eitherMessage = "Either test case IDs or a selection must be provided, not both";

    assertThat(violations(build.apply(IDS, null))).as(request).isEmpty();
    assertThat(violations(build.apply(null, selectAll(true)))).as(request).isEmpty();
    assertThat(violations(build.apply(IDS, selectAll(true)))).as(request)
        .containsExactly(eitherMessage);
    assertThat(violations(build.apply(List.of(), null))).as(request)
        .containsExactly(eitherMessage);
    assertThat(violations(build.apply(null, selectAll(false)))).as(request)
        .containsExactly("selection.selectAll must be true");
  }

  @Test
  void idsOrSelectionShouldNotBeSerialized() {
    var json = JsonMapper.builder().build().writeValueAsString(
        BatchDeleteTestCasesRQ.builder().selection(selectAll(true)).build());

    assertThat(json).doesNotContain("testCaseIdsOrSelectionPresent");
  }

  static Stream<Arguments> addRequests() {
    return Stream.of(
        Arguments.of("add to test plan", (BiFunction<List<Long>, List<Long>, Object>)
            (ids, folderIds) -> BatchAddTestCasesToPlanRQ.builder().testCaseIds(ids)
                .folderIds(folderIds).selection(selectAll(true)).build()),
        Arguments.of("add to launch", (BiFunction<List<Long>, List<Long>, Object>)
            (ids, folderIds) -> BatchAddTestCasesToLaunchRQ.builder().testCaseIds(ids)
                .folderIds(folderIds).selection(selectAll(true)).build()),
        Arguments.of("create launch", (BiFunction<List<Long>, List<Long>, Object>)
            (ids, folderIds) -> CreateTmsManualLaunchRQ.builder().testCaseIds(ids)
                .folderIds(folderIds).selection(selectAll(true)).build()),
        Arguments.of("create test plan", (BiFunction<List<Long>, List<Long>, Object>)
            (ids, folderIds) -> createTestPlan(ids, folderIds, selectAll(true))));
  }

  private static CreateTmsTestPlanRQ createTestPlan(List<Long> ids, List<Long> folderIds,
      TmsBatchSelectionRQ selection) {
    var request = new CreateTmsTestPlanRQ();
    request.setName("Plan");
    request.setMilestoneId(3L);
    request.setTestCaseIds(ids);
    request.setFolderIds(folderIds);
    request.setSelection(selection);
    return request;
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("addRequests")
  void addSelectionShouldNotBeCombinedWithIdsOrFolders(String request,
      BiFunction<List<Long>, List<Long>, Object> build) {
    var aloneMessage = "A selection cannot be combined with test case IDs or folder IDs";

    assertThat(violations(build.apply(null, null))).as(request).isEmpty();
    assertThat(violations(build.apply(IDS, null))).as(request).containsExactly(aloneMessage);
    assertThat(violations(build.apply(null, IDS))).as(request).containsExactly(aloneMessage);
  }

  @Test
  void createTestPlanShouldValidateItsSelection() {
    assertThat(violations(createTestPlan(null, null, null))).isEmpty();
    assertThat(violations(createTestPlan(null, null, selectAll(false))))
        .containsExactly("selection.selectAll must be true");
  }

  @Test
  void createTestPlanShouldNotSerializeTheValidationProperties() {
    var json = JsonMapper.builder().build()
        .writeValueAsString(createTestPlan(null, null, selectAll(true)));

    assertThat(json).contains("\"selection\"").doesNotContain("selectionAlone")
        .doesNotContain("hasTestCases");
  }

  @Test
  void executionIdsOrSelectionShouldTakeExactlyOneOfThem() {
    var eitherMessage = "Either execution IDs or a selection must be provided, not both";

    assertThat(violations(BatchDeleteTestCaseExecutionsRQ.builder().executionIds(IDS).build()))
        .isEmpty();
    assertThat(violations(BatchDeleteTestCaseExecutionsRQ.builder()
        .selection(selectAll(true)).build())).isEmpty();
    assertThat(violations(BatchDeleteTestCaseExecutionsRQ.builder().executionIds(IDS)
        .selection(selectAll(true)).build())).containsExactly(eitherMessage);
    assertThat(violations(BatchDeleteTestCaseExecutionsRQ.builder().build()))
        .containsExactly(eitherMessage);
  }
}
