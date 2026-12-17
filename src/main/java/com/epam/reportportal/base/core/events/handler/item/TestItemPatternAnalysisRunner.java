/*
 * Copyright 2025 EPAM Systems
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

import com.epam.reportportal.base.core.analyzer.pattern.handler.ItemsPatternsAnalyzer;
import com.epam.reportportal.base.core.events.domain.item.TestItemFinishedEvent;
import com.epam.reportportal.base.core.events.handler.ConfigurableEventHandler;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.ProjectAttributeEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.TestItemIssueGroup;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueEntity;
import java.util.Collections;
import java.util.Map;
import org.apache.commons.lang3.BooleanUtils;
import org.springframework.stereotype.Service;

/**
 * Runs pattern analysis when a test item is finished.
 *
 * <p>Runs for an item with the attribute {@code immediatePatternAnalysis=true}. Also runs, when auto pattern analysis
 * is enabled for the project, for a {@code To Investigate} item with the system attribute
 * {@code immediateAutoAnalysis=true}: immediate auto-analysis moves such an item out of {@code To Investigate} before
 * the launch finishes, so the launch-level pattern analysis would never see it.
 *
 * @author <a href="mailto:pavel_bortnik@epam.com">Pavel Bortnik</a>
 */
@Service
public class TestItemPatternAnalysisRunner implements
    ConfigurableEventHandler<TestItemFinishedEvent, Map<String, String>> {

  public static final String IMMEDIATE_PATTERN_ANALYSIS = "immediatePatternAnalysis";

  private final ItemsPatternsAnalyzer patternsAnalyzer;

  public TestItemPatternAnalysisRunner(ItemsPatternsAnalyzer patternsAnalyzer) {
    this.patternsAnalyzer = patternsAnalyzer;
  }

  /**
   * Applies to an item that has the attribute {@code immediatePatternAnalysis=true}, or that has the system attribute
   * {@code immediateAutoAnalysis=true} and a {@code To Investigate} issue.
   */
  @Override
  public boolean isApplicable(TestItemFinishedEvent event) {
    final TestItem testItem = event.getTestItem();
    return isImmediatePatternAnalysis(testItem) || isImmediateAutoAnalysis(testItem);
  }

  @Override
  public void handle(TestItemFinishedEvent event, Map<String, String> config) {
    final TestItem testItem = event.getTestItem();
    if (isImmediatePatternAnalysis(testItem) || isAutoPatternAnalysisEnabled(config)) {
      patternsAnalyzer.analyze(event.getProjectId(), testItem.getLaunchId(),
          Collections.singletonList(testItem.getItemId()));
    }
  }

  private static boolean isImmediatePatternAnalysis(TestItem testItem) {
    return testItem.getAttributes().stream()
        .anyMatch(it -> IMMEDIATE_PATTERN_ANALYSIS.equals(it.getKey())
            && Boolean.parseBoolean(it.getValue()));
  }

  private static boolean isImmediateAutoAnalysis(TestItem testItem) {
    final boolean requested = testItem.getAttributes().stream()
        .anyMatch(it -> IMMEDIATE_AUTO_ANALYSIS.equals(it.getKey())
            && Boolean.parseBoolean(it.getValue()) && it.isSystem());
    if (!requested || testItem.getItemResults() == null) {
      return false;
    }
    final IssueEntity issue = testItem.getItemResults().getIssue();
    return issue != null && TestItemIssueGroup.TO_INVESTIGATE.equals(
        issue.getIssueType().getIssueGroup().getTestItemIssueGroup());
  }

  private static boolean isAutoPatternAnalysisEnabled(Map<String, String> config) {
    return BooleanUtils.toBoolean(
        config.get(ProjectAttributeEnum.AUTO_PATTERN_ANALYZER_ENABLED.getAttribute()));
  }
}
