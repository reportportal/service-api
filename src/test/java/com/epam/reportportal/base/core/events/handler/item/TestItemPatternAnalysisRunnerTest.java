/*
 * Copyright 2023 EPAM Systems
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

package com.epam.reportportal.base.core.events.handler.item;

import static com.epam.reportportal.base.core.events.handler.item.TestItemAutoAnalysisRunner.IMMEDIATE_AUTO_ANALYSIS;
import static com.epam.reportportal.base.core.events.handler.item.TestItemPatternAnalysisRunner.IMMEDIATE_PATTERN_ANALYSIS;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.epam.reportportal.base.core.analyzer.pattern.handler.proxy.ItemsPatternAnalyzeProducer;
import com.epam.reportportal.base.core.events.domain.item.TestItemFinishedEvent;
import com.epam.reportportal.base.infrastructure.persistence.entity.ItemAttribute;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.ProjectAttributeEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.TestItemIssueGroup;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItemResults;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueEntity;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueGroup;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueType;
import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * @author <a href="mailto:pavel_bortnik@epam.com">Pavel Bortnik</a>
 */
public class TestItemPatternAnalysisRunnerTest {

  private final ItemsPatternAnalyzeProducer itemsPatternAnalyzer = mock(
      ItemsPatternAnalyzeProducer.class);
  private final TestItemPatternAnalysisRunner runner = new TestItemPatternAnalysisRunner(
      itemsPatternAnalyzer);

  @Test
  void notApplicableWithoutAttribute() {
    TestItem testItem = new TestItem();
    TestItemFinishedEvent event = new TestItemFinishedEvent(testItem, 1L);
    assertFalse(runner.isApplicable(event));
  }

  @Test
  void notApplicableWithFalseFlag() {
    TestItem testItem = new TestItem();
    testItem.setItemId(1L);
    testItem.setLaunchId(1L);
    var itemAttr = new ItemAttribute(IMMEDIATE_PATTERN_ANALYSIS, "false", true);
    var hash = new HashSet<ItemAttribute>();
    hash.add(itemAttr);
    testItem.setAttributes(hash);

    TestItemFinishedEvent event = new TestItemFinishedEvent(testItem, 1L);
    assertFalse(runner.isApplicable(event));
  }

  @Test
  void applicableWithNonSystemTrueFlag() {
    TestItem testItem = new TestItem();
    testItem.setAttributes(
        Sets.newHashSet(new ItemAttribute(IMMEDIATE_PATTERN_ANALYSIS, "true", false)));
    assertTrue(runner.isApplicable(new TestItemFinishedEvent(testItem, 1L)));
  }

  @Test
  void shouldInvokePatternAnalyzer() {
    TestItem testItem = new TestItem();
    testItem.setItemId(1L);
    testItem.setLaunchId(1L);
    testItem.setAttributes(
        Sets.newHashSet(new ItemAttribute(IMMEDIATE_PATTERN_ANALYSIS, "true", true)));
    TestItemFinishedEvent event = new TestItemFinishedEvent(testItem, 1L);
    assertTrue(runner.isApplicable(event));
    runner.handle(event, Collections.emptyMap());

    verify(itemsPatternAnalyzer, times(1)).analyze(1L, 1L, Lists.newArrayList(1L));
  }

  @Test
  void applicableWithImmediateAutoAnalysisOnToInvestigateItem() {
    TestItem item = item(TestItemIssueGroup.TO_INVESTIGATE,
        new ItemAttribute(IMMEDIATE_AUTO_ANALYSIS, "true", true));
    assertTrue(runner.isApplicable(new TestItemFinishedEvent(item, 1L)));
  }

  @Test
  void notApplicableWithImmediateAutoAnalysisOnNonToInvestigateItem() {
    TestItem item = item(TestItemIssueGroup.PRODUCT_BUG,
        new ItemAttribute(IMMEDIATE_AUTO_ANALYSIS, "true", true));
    assertFalse(runner.isApplicable(new TestItemFinishedEvent(item, 1L)));
  }

  @Test
  void notApplicableWithNonSystemImmediateAutoAnalysis() {
    TestItem item = item(TestItemIssueGroup.TO_INVESTIGATE,
        new ItemAttribute(IMMEDIATE_AUTO_ANALYSIS, "true", false));
    assertFalse(runner.isApplicable(new TestItemFinishedEvent(item, 1L)));
  }

  @Test
  void notApplicableWithImmediateAutoAnalysisWithoutIssue() {
    TestItem item = new TestItem();
    item.setItemResults(new TestItemResults());
    item.getAttributes().add(new ItemAttribute(IMMEDIATE_AUTO_ANALYSIS, "true", true));
    assertFalse(runner.isApplicable(new TestItemFinishedEvent(item, 1L)));
  }

  @Test
  void immediateAutoAnalysisItemIsAnalyzedWhenPatternAnalysisEnabled() {
    TestItem item = item(TestItemIssueGroup.TO_INVESTIGATE,
        new ItemAttribute(IMMEDIATE_AUTO_ANALYSIS, "true", true));
    runner.handle(new TestItemFinishedEvent(item, 1L),
        Map.of(ProjectAttributeEnum.AUTO_PATTERN_ANALYZER_ENABLED.getAttribute(), "true"));

    verify(itemsPatternAnalyzer, times(1)).analyze(1L, 2L, Lists.newArrayList(3L));
  }

  @Test
  void immediateAutoAnalysisItemIsSkippedWhenPatternAnalysisDisabled() {
    TestItem item = item(TestItemIssueGroup.TO_INVESTIGATE,
        new ItemAttribute(IMMEDIATE_AUTO_ANALYSIS, "true", true));
    runner.handle(new TestItemFinishedEvent(item, 1L),
        Map.of(ProjectAttributeEnum.AUTO_PATTERN_ANALYZER_ENABLED.getAttribute(), "false"));

    verifyNoInteractions(itemsPatternAnalyzer);
  }

  private static TestItem item(TestItemIssueGroup group, ItemAttribute attribute) {
    IssueType issueType = new IssueType();
    issueType.setIssueGroup(new IssueGroup(group));
    IssueEntity issue = new IssueEntity();
    issue.setIssueType(issueType);
    TestItemResults results = new TestItemResults();
    results.setIssue(issue);
    TestItem item = new TestItem();
    item.setItemId(3L);
    item.setLaunchId(2L);
    item.setItemResults(results);
    item.getAttributes().add(attribute);
    return item;
  }
}
