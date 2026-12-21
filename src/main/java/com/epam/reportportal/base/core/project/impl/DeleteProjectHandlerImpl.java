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

package com.epam.reportportal.base.core.project.impl;

import static com.epam.reportportal.base.core.analyzer.auto.impl.AnalyzerStatusCache.AUTO_ANALYZER_KEY;
import static com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule.expect;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.NOT_FOUND;
import static com.epam.reportportal.base.ws.converter.converters.ExceptionConverter.TO_ERROR_RS;

import com.epam.reportportal.base.core.analyzer.auto.LogIndexer;
import com.epam.reportportal.base.core.analyzer.auto.client.AnalyzerServiceClient;
import com.epam.reportportal.base.core.analyzer.auto.impl.AnalyzerStatusCache;
import com.epam.reportportal.base.core.analyzer.auto.impl.AnalyzerUtils;
import com.epam.reportportal.base.core.events.domain.ProjectBulkDeletedEvent;
import com.epam.reportportal.base.core.events.domain.ProjectDeletedEvent;
import com.epam.reportportal.base.core.events.domain.ProjectIndexEvent;
import com.epam.reportportal.base.core.group.GroupAccessCacheEvictor;
import com.epam.reportportal.base.core.log.LogService;
import com.epam.reportportal.base.core.project.DeleteProjectHandler;
import com.epam.reportportal.base.core.remover.ContentRemover;
import com.epam.reportportal.base.core.tms.service.TmsAttachmentService;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.AttachmentRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.IssueTypeRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectUserRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueType;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectIssueType;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.infrastructure.persistence.util.AfterCommit;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.DeleteBulkRS;
import com.epam.reportportal.base.reporting.OperationCompletionRS;
import com.google.common.cache.Cache;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Removes a project and related data.
 *
 * @author Pavel Bortnik
 */
@Service
@Transactional
@RequiredArgsConstructor
public class DeleteProjectHandlerImpl implements DeleteProjectHandler {

  private final ProjectRepository projectRepository;

  private final UserRepository userRepository;

  private final LogIndexer logIndexer;

  private final AnalyzerServiceClient analyzerServiceClient;

  private final AnalyzerStatusCache analyzerStatusCache;

  private final ApplicationEventPublisher applicationEventPublisher;

  private final IssueTypeRepository issueTypeRepository;

  private final ContentRemover<Project> projectContentRemover;

  private final LogRepository logRepository;

  private final AttachmentRepository attachmentRepository;

  private final LogService logService;

  private final TmsAttachmentService tmsAttachmentService;

  private final ProjectUserRepository projectUserRepository;
  private final GroupAccessCacheEvictor groupAccessCacheEvictor;

  @Override
  public OperationCompletionRS deleteProject(Long projectId, ReportPortalUser user) {
    Project project = getProjectById(projectId);
    List<Long> userIds = projectUserRepository.findUserIdsByProjectId(projectId);
    OperationCompletionRS operationCompletionRs = deleteProject(project);

    publishSpecialProjectDeletedEvent(user, project, userIds);
    return operationCompletionRs;
  }

  private void publishSpecialProjectDeletedEvent(ReportPortalUser user, Project project, List<Long> userIds) {
    if (Objects.nonNull(user)) {
      Long userId = user.getUserId();
      String username = user.getUsername();
      applicationEventPublisher.publishEvent(
          new ProjectDeletedEvent(userId, username, project.getId(), project.getName(),
              project.getOrganizationId(), userIds));
    } else {
      applicationEventPublisher.publishEvent(
          new ProjectDeletedEvent(project.getId(), "personal_project",
              project.getOrganizationId(), userIds));
    }
  }

  private Project getProjectById(Long projectId) {
    return projectRepository.findById(projectId)
        .orElseThrow(() -> new ReportPortalException(NOT_FOUND, "Project " + projectId));
  }

  @Override
  public DeleteBulkRS bulkDeleteProjects(List<Long> ids, ReportPortalUser user) {
    final List<ReportPortalException> exceptions = Lists.newArrayList();
    final Map<Long, String> deletedProjectsMap = Maps.newHashMap();
    ids.forEach(projectId -> {
      try {
        Project project = getProjectById(projectId);
        deleteProject(project);
        deletedProjectsMap.put(projectId, project.getName());
      } catch (ReportPortalException ex) {
        exceptions.add(ex);
      }
    });

    publishProjectBulkDeletedEvent(user, deletedProjectsMap.values());

    return new DeleteBulkRS(List.copyOf(deletedProjectsMap.keySet()), Collections.emptyList(),
        exceptions.stream().map(TO_ERROR_RS).toList()
    );
  }

  private void publishProjectBulkDeletedEvent(ReportPortalUser user, Collection<String> names) {
    ProjectBulkDeletedEvent bulkDeletedEvent =
        new ProjectBulkDeletedEvent(user.getUserId(), user.getUsername(), names);
    applicationEventPublisher.publishEvent(bulkDeletedEvent);
  }

  @Override
  public OperationCompletionRS deleteProjectIndex(String projectKey, String username) {
    expect(analyzerServiceClient.hasClients(), Predicate.isEqual(true)).verify(
        ErrorType.UNABLE_INTERACT_WITH_INTEGRATION, "There are no analyzer deployed.");

    Project project = projectRepository.findByKey(projectKey)
        .orElseThrow(() -> new ReportPortalException(ErrorType.PROJECT_KEY_NOT_FOUND, projectKey));

    User user = userRepository.findByLogin(username)
        .orElseThrow(() -> new ReportPortalException(ErrorType.USER_NOT_FOUND, username));

    expect(AnalyzerUtils.getAnalyzerConfig(project).isIndexingRunning(),
        Predicate.isEqual(false)
    ).verify(ErrorType.FORBIDDEN_OPERATION,
        "Index can not be removed until index generation proceeds."
    );

    Cache<Long, Long> analyzeStatus = analyzerStatusCache.getAnalyzeStatus(AUTO_ANALYZER_KEY)
        .orElseThrow(
            () -> new ReportPortalException(ErrorType.ANALYZER_NOT_FOUND, AUTO_ANALYZER_KEY));
    expect(analyzeStatus.asMap().containsValue(project.getId()), Predicate.isEqual(false)).verify(
        ErrorType.FORBIDDEN_OPERATION, "Index can not be removed until index generation proceeds.");

    logIndexer.deleteIndex(project.getId());
    applicationEventPublisher.publishEvent(
        new ProjectIndexEvent(user.getId(), user.getLogin(), project.getId(), project.getName(),
            false, project.getOrganizationId()
        ));
    return new OperationCompletionRS(
        "Project index with key = '" + projectKey + "' is successfully deleted.");
  }

  @Override
  public OperationCompletionRS deleteProject(Project project) {
    Set<Long> defaultIssueTypeIds =
        issueTypeRepository.getDefaultIssueTypes().stream().map(IssueType::getId)
            .collect(Collectors.toSet());
    Set<IssueType> issueTypesToRemove =
        project.getProjectIssueTypes().stream().map(ProjectIssueType::getIssueType)
            .filter(issueType -> !defaultIssueTypeIds.contains(issueType.getId()))
            .collect(Collectors.toSet());
    issueTypeRepository.deleteAll(issueTypesToRemove);
    logIndexer.deleteIndexAsync(project.getId());
    analyzerServiceClient.removeSuggest(project.getId());
    logRepository.deleteByProjectId(project.getId());
    attachmentRepository.moveForDeletionByProjectId(project.getId());
    tmsAttachmentService.deleteAllByProjectId(project.getId());
    projectContentRemover.remove(project);
    projectRepository.delete(project);
    groupAccessCacheEvictor.evictAll();
    // the log storage documents cannot be restored by a rollback, so they are removed only once the
    // project deletion and everything that follows it in the transaction have committed
    Long projectId = project.getId();
    AfterCommit.run("delete the log storage documents of project " + projectId,
        () -> logService.deleteLogMessageByProject(projectId));

    return new OperationCompletionRS(
        "Project with id = '" + project.getId() + "' has been successfully deleted.");
  }
}
