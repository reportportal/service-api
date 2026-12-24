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

package com.epam.reportportal.base.demodata.world;

import com.epam.reportportal.base.core.analyzer.auto.AnalyzerService;
import com.epam.reportportal.base.core.analyzer.auto.LogIndexer;
import com.epam.reportportal.base.core.analyzer.auto.impl.AnalyzerUtils;
import com.epam.reportportal.base.core.analyzer.auto.strategy.analyze.AnalyzeItemsMode;
import com.epam.reportportal.base.core.analyzer.pattern.service.LaunchPatternAnalyzer;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.EnumSet;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The analyses a demo launch gets instead of the ones {@code LaunchFinishedEvent} would trigger. Both run on a launch
 * that is already committed, each in its own transaction (the project's lazy attributes are read inside it).
 * Auto-analysis never runs.
 */
@Service
@RequiredArgsConstructor
public class DemoWorldAnalysis {

  private final LaunchRepository launchRepository;
  private final ProjectRepository projectRepository;
  private final LaunchPatternAnalyzer launchPatternAnalyzer;
  private final AnalyzerService analyzerService;
  private final LogIndexer logIndexer;

  /**
   * Sends the To Investigate items of the launch to pattern analysis, like {@code LaunchPatternAnalysisRunner}. The
   * items are selected now; the matching itself runs asynchronously and does not depend on the issue type any more,
   * so decisions written afterwards do not lose matches.
   *
   * @param launchId the launch
   */
  @Transactional
  public void analysePatterns(Long launchId) {
    launchPatternAnalyzer.analyzeLaunch(launch(launchId),
        EnumSet.of(AnalyzeItemsMode.TO_INVESTIGATE, AnalyzeItemsMode.IGNORE_IMMEDIATE));
  }

  /**
   * Indexes the launch logs for the analyzer, when an analyzer is deployed.
   *
   * @param launchId  the launch
   * @param projectId its project
   * @return {@code true} when the logs were sent for indexing
   */
  @Transactional(readOnly = true)
  public boolean indexLogs(Long launchId, Long projectId) {
    if (!analyzerService.hasAnalyzers()) {
      return false;
    }
    Project project = projectRepository.findById(projectId)
        .orElseThrow(() -> new ReportPortalException(ErrorType.PROJECT_ID_NOT_FOUND, projectId));
    logIndexer.indexLaunchLogs(launch(launchId), AnalyzerUtils.getAnalyzerConfig(project));
    return true;
  }

  private Launch launch(Long id) {
    return launchRepository.findById(id).orElseThrow(() -> new ReportPortalException(ErrorType.LAUNCH_NOT_FOUND, id));
  }
}
