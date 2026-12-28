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

import com.epam.reportportal.base.core.project.UpdateProjectHandler;
import com.epam.reportportal.base.core.project.settings.CreateProjectSettingsHandler;
import com.epam.reportportal.base.demodata.world.model.DemoIssue;
import com.epam.reportportal.base.demodata.world.model.DemoPackSettings;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.PatternTemplateRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.model.ValidationConstraints;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.ProjectAttributeEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueType;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectIssueType;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectUtils;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.project.UpdateProjectRQ;
import com.epam.reportportal.base.model.project.config.CreateIssueSubTypeRQ;
import com.epam.reportportal.base.model.project.config.ProjectConfigurationUpdate;
import com.epam.reportportal.base.model.project.config.pattern.CreatePatternTemplateRQ;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Set;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies the settings of a demo pack to a project, before any launch is written:
 * <ul>
 *   <li>project attributes, through {@link UpdateProjectHandler}. {@code analyzer.isAutoAnalyzerEnabled} is never
 *   changed: the generator does not switch auto-analysis off, it simply never triggers it;</li>
 *   <li>defect sub-types, through {@link CreateProjectSettingsHandler}; a sub-type with the same group and long name
 *   that the project already has is reused;</li>
 *   <li>pattern rules, through {@link CreateProjectSettingsHandler}; a rule with the same name is left as it is.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class DemoWorldSettingsWriter {

  private static final Logger LOGGER = LoggerFactory.getLogger(DemoWorldSettingsWriter.class);

  private final UpdateProjectHandler updateProjectHandler;
  private final CreateProjectSettingsHandler createProjectSettingsHandler;
  private final ProjectRepository projectRepository;
  private final PatternTemplateRepository patternTemplateRepository;

  /**
   * @param settings   the pack settings
   * @param user       the user the changes are made by
   * @param membership the target project
   * @return what the launch writers need: sub-type locators and whether pattern analysis is on
   */
  @Transactional
  public AppliedSettings apply(DemoPackSettings settings, ReportPortalUser user, MembershipDetails membership) {
    String projectKey = membership.getProjectKey();
    applyAttributes(settings, user, projectKey);
    Map<String, String> locators = applySubtypes(settings, user, membership);
    applyPatterns(settings, user, membership);
    Project project = project(projectKey);
    boolean patternAnalysis = Boolean.parseBoolean(ProjectUtils.getConfigParameters(project.getProjectAttributes())
        .get(ProjectAttributeEnum.AUTO_PATTERN_ANALYZER_ENABLED.getAttribute()));
    return new AppliedSettings(Map.copyOf(locators), patternAnalysis);
  }

  private void applyAttributes(DemoPackSettings settings, ReportPortalUser user, String projectKey) {
    Map<String, String> attributes = new LinkedHashMap<>(
        settings.projectAttributes() == null ? Map.of() : settings.projectAttributes());
    if (attributes.remove(ProjectAttributeEnum.AUTO_ANALYZER_ENABLED.getAttribute()) != null) {
      LOGGER.info("Demo settings: '{}' is left as the project has it",
          ProjectAttributeEnum.AUTO_ANALYZER_ENABLED.getAttribute());
    }
    if (attributes.isEmpty()) {
      return;
    }
    ProjectConfigurationUpdate configuration = new ProjectConfigurationUpdate();
    configuration.setProjectAttributes(attributes);
    UpdateProjectRQ rq = new UpdateProjectRQ();
    rq.setConfiguration(configuration);
    updateProjectHandler.updateProject(projectKey, rq, user);
  }

  /**
   * Checks before any write that the sub-types the pack adds fit into the project: a project has at most
   * {@value ValidationConstraints#MAX_ISSUE_TYPES_AND_SUBTYPES} defect types and sub-types together.
   *
   * @param settings   the pack's settings
   * @param membership the target project
   * @throws ReportPortalException 409 when they do not fit
   */
  @Transactional(readOnly = true)
  public void checkSubtypes(DemoPackSettings settings, MembershipDetails membership) {
    Set<String> existing = new HashSet<>();
    List<ProjectIssueType> types = project(membership.getProjectKey()).getProjectIssueTypes().stream().toList();
    for (ProjectIssueType projectIssueType : types) {
      IssueType type = projectIssueType.getIssueType();
      existing.add(key(type.getIssueGroup().getTestItemIssueGroup().getValue(), type.getLongName()));
    }
    long added = settings.defectTypes().stream().filter(d -> !existing.contains(key(d.group(), d.longName())))
        .count();
    if (types.size() + added > ValidationConstraints.MAX_ISSUE_TYPES_AND_SUBTYPES) {
      throw new ReportPortalException(ErrorType.DEMO_DATA_CONFLICT, "The demo data adds " + added + " defect types, "
          + "and the project has " + types.size() + " of at most " + ValidationConstraints.MAX_ISSUE_TYPES_AND_SUBTYPES
          + ". Delete some defect types of the project first.");
    }
  }

  private Map<String, String> applySubtypes(DemoPackSettings settings, ReportPortalUser user,
      MembershipDetails membership) {
    Map<String, String> existing = new HashMap<>();
    for (ProjectIssueType projectIssueType : project(membership.getProjectKey()).getProjectIssueTypes()) {
      IssueType type = projectIssueType.getIssueType();
      existing.put(key(type.getIssueGroup().getTestItemIssueGroup().getValue(), type.getLongName()),
          type.getLocator());
    }
    Map<String, String> locators = new HashMap<>();
    for (DemoPackSettings.DefectType defectType : settings.defectTypes()) {
      String typeRef = defectType.group().toUpperCase(Locale.ROOT);
      String locator = existing.get(key(typeRef, defectType.longName()));
      if (locator == null) {
        CreateIssueSubTypeRQ rq = new CreateIssueSubTypeRQ();
        rq.setTypeRef(typeRef);
        rq.setLongName(defectType.longName());
        rq.setShortName(defectType.shortName());
        rq.setColor(defectType.color());
        locator = createProjectSettingsHandler.createProjectIssueSubType(membership.getProjectKey(), user, rq)
            .getLocator();
      }
      locators.put(DemoIssue.SUBTYPE_PREFIX + defectType.longName(), locator);
    }
    return locators;
  }

  private void applyPatterns(DemoPackSettings settings, ReportPortalUser user, MembershipDetails membership) {
    for (DemoPackSettings.Pattern pattern : settings.patterns()) {
      if (patternTemplateRepository.existsByProjectIdAndNameIgnoreCase(membership.getProjectId(), pattern.name())) {
        LOGGER.info("Demo settings: pattern rule '{}' exists in project '{}', left as it is", pattern.name(),
            membership.getProjectKey());
        continue;
      }
      CreatePatternTemplateRQ rq = new CreatePatternTemplateRQ();
      rq.setName(pattern.name());
      rq.setType(pattern.type());
      rq.setValue(pattern.value());
      rq.setEnabled(pattern.enabled());
      createProjectSettingsHandler.createPatternTemplate(membership.getProjectKey(), rq, user);
    }
  }

  private Project project(String projectKey) {
    return projectRepository.findByKey(projectKey)
        .orElseThrow(() -> new ReportPortalException(ErrorType.PROJECT_KEY_NOT_FOUND, projectKey));
  }

  private static String key(String group, String longName) {
    return group.toUpperCase(Locale.ROOT) + "|" + longName;
  }

  /**
   * The settings the launch writers need.
   *
   * @param subtypeLocators {@code subtype:<long name>} to the locator of the sub-type in the project
   * @param patternAnalysis {@code true} when the project runs pattern analysis on finished launches
   */
  public record AppliedSettings(Map<String, String> subtypeLocators, boolean patternAnalysis) {

    /**
     * @param type an issue type of the export: a built-in locator or {@code subtype:<long name>}
     * @return the locator to write
     */
    public String locator(String type) {
      if (type != null && type.startsWith(DemoIssue.SUBTYPE_PREFIX)) {
        String locator = subtypeLocators.get(type);
        if (locator == null) {
          throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR, "Unknown demo defect type " + type);
        }
        return locator;
      }
      return type;
    }
  }
}
