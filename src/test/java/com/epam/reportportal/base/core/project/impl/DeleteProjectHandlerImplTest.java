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

package com.epam.reportportal.base.core.project.impl;

import static com.epam.reportportal.base.OrganizationUtil.TEST_PROJECT_KEY;
import static com.epam.reportportal.base.ReportPortalUserUtil.getRpUser;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.analyzer.auto.LogIndexer;
import com.epam.reportportal.base.core.analyzer.auto.client.AnalyzerServiceClient;
import com.epam.reportportal.base.core.analyzer.auto.impl.AnalyzerStatusCache;
import com.epam.reportportal.base.core.events.domain.ProjectDeletedEvent;
import com.epam.reportportal.base.core.events.domain.ProjectIndexEvent;
import com.epam.reportportal.base.core.group.GroupAccessCacheEvictor;
import com.epam.reportportal.base.core.log.LogService;
import com.epam.reportportal.base.core.remover.ContentRemover;
import com.epam.reportportal.base.core.tms.service.TmsAttachmentService;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.AttachmentRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.IssueTypeRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectUserRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.attribute.Attribute;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectAttribute;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.OperationCompletionRS;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.collect.Sets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * @author <a href="mailto:ihar_kahadouski@epam.com">Ihar Kahadouski</a>
 */
@ExtendWith(MockitoExtension.class)
class DeleteProjectHandlerImplTest {

  @Mock
  private ProjectRepository projectRepository;

  @Mock
  private UserRepository userRepository;

  @Mock
  private LogIndexer logIndexer;

  @Mock
  private AnalyzerServiceClient analyzerServiceClient;

  @Mock
  private AnalyzerStatusCache analyzerStatusCache;

  @Mock
  private ApplicationEventPublisher applicationEventPublisher;

  @Mock
  private IssueTypeRepository issueTypeRepository;

  @Mock
  private ContentRemover<Project> projectContentRemover;

  @Mock
  private LogRepository logRepository;

  @Mock
  private AttachmentRepository attachmentRepository;

  @Mock
  private LogService logService;

  @Mock
  private TmsAttachmentService tmsAttachmentService;

  @Mock
  private ProjectUserRepository projectUserRepository;

  @Mock
  private GroupAccessCacheEvictor groupAccessCacheEvictor;

  @InjectMocks
  private DeleteProjectHandlerImpl handler;

  @Test
  void deleteNotExistProject() {
    Long projectId = 1L;
    ReportPortalUser user =
        getRpUser("test", UserRole.ADMINISTRATOR, OrganizationRole.MEMBER, ProjectRole.EDITOR, 1L);

    when(projectRepository.findById(projectId)).thenReturn(Optional.empty());

    ReportPortalException exception =
        assertThrows(ReportPortalException.class, () -> handler.deleteProject(projectId, user));

    assertEquals("'Project 1' not found. Did you use correct ID?", exception.getMessage());
  }

  @Test
  void deleteIndexOnNotExistProject() {
    String projectKey = "notExist";
    when(analyzerServiceClient.hasClients()).thenReturn(true);
    when(projectRepository.findByKey(projectKey)).thenReturn(Optional.empty());

    ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> handler.deleteProjectIndex(projectKey, "user"));

    assertEquals("Project 'notExist' not found. Did you use correct project key?",
        exception.getMessage());
  }

  @Test
  void deleteProjectIndexByNotExistUser() {
    String projectKey = "notExist";
    String userName = "user";
    when(analyzerServiceClient.hasClients()).thenReturn(true);
    when(projectRepository.findByKey(projectKey)).thenReturn(Optional.of(new Project()));
    when(userRepository.findByLogin(userName)).thenReturn(Optional.empty());

    ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> handler.deleteProjectIndex(projectKey, "user"));

    assertEquals("User 'user' not found.", exception.getMessage());
  }

  @Test
  void deleteIndexWhenIndexingRunning() {
    String userName = "user";
    Long projectId = 1L;
    when(analyzerServiceClient.hasClients()).thenReturn(true);
    when(projectRepository.findByKey(TEST_PROJECT_KEY)).thenReturn(
        Optional.of(getProjectWithAnalyzerAttributes(projectId, true)));
    when(userRepository.findByLogin(userName)).thenReturn(Optional.of(new User()));

    ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> handler.deleteProjectIndex(TEST_PROJECT_KEY, "user"));

    assertEquals("Forbidden operation. Index can not be removed until index generation proceeds.",
        exception.getMessage());
  }

  @Test
  void deleteIndexWhenIndexingCacheNotInvalidated() {
    String projectKey = TEST_PROJECT_KEY;
    String userName = "user";
    Long projectId = 1L;
    when(analyzerServiceClient.hasClients()).thenReturn(true);
    when(projectRepository.findByKey(projectKey)).thenReturn(
        Optional.of(getProjectWithAnalyzerAttributes(projectId, false)));
    when(userRepository.findByLogin(userName)).thenReturn(Optional.of(new User()));
    Cache<Long, Long> cache = CacheBuilder.newBuilder().build();
    cache.put(2L, projectId);
    when(analyzerStatusCache.getAnalyzeStatus(AnalyzerStatusCache.AUTO_ANALYZER_KEY)).thenReturn(
        Optional.of(cache));

    ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> handler.deleteProjectIndex(projectKey, "user"));

    assertEquals("Forbidden operation. Index can not be removed until index generation proceeds.",
        exception.getMessage());
  }

  @Test
  void deleteIndexWhenThereAreNoAnalyzers() {
    String projectName = TEST_PROJECT_KEY;
    when(analyzerServiceClient.hasClients()).thenReturn(false);

    ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> handler.deleteProjectIndex(projectName, "user"));

    assertEquals("Impossible interact with integration. There are no analyzer deployed.",
        exception.getMessage());
  }

  @Test
  void happyDeleteIndex() {
    String userName = "user";
    Long projectId = 1L;
    Project project = getProjectWithAnalyzerAttributes(projectId, false);
    project.setName(TEST_PROJECT_KEY);
    when(projectRepository.findByKey(TEST_PROJECT_KEY)).thenReturn(Optional.of(project));
    when(userRepository.findByLogin(userName)).thenReturn(Optional.of(new User()));
    when(analyzerStatusCache.getAnalyzeStatus(AnalyzerStatusCache.AUTO_ANALYZER_KEY)).thenReturn(
        Optional.of(CacheBuilder.newBuilder()
            .build()));
    when(analyzerServiceClient.hasClients()).thenReturn(true);

    OperationCompletionRS response = handler.deleteProjectIndex(TEST_PROJECT_KEY, "user");

    verify(logIndexer, times(1)).deleteIndex(projectId);
    verify(applicationEventPublisher).publishEvent(any(ProjectIndexEvent.class));

    assertEquals(response.getResultMessage(),
        "Project index with key = '" + TEST_PROJECT_KEY + "' is successfully deleted.");

  }

  @Test
  void deleteProjectTest() {
    String projectName = TEST_PROJECT_KEY;
    Long projectId = 1L;
    List<Long> userIds = List.of(10L, 20L);
    Project project = getProjectWithAnalyzerAttributes(projectId, false);
    project.setName(projectName);
    ReportPortalUser user =
        getRpUser("test", UserRole.ADMINISTRATOR, OrganizationRole.MEMBER, ProjectRole.EDITOR, 1L);

    when(issueTypeRepository.getDefaultIssueTypes()).thenReturn(new ArrayList<>());
    when(projectRepository.findById(1L)).thenReturn(Optional.of(project));
    when(projectUserRepository.findUserIdsByProjectId(1L)).thenReturn(userIds);
    when(logRepository.deleteByProjectId(1L)).thenReturn(10);

    OperationCompletionRS response = handler.deleteProject(1L, user);

    verify(projectContentRemover, times(1)).remove(project);
    verify(logIndexer, times(1)).deleteIndexAsync(projectId);
    verify(analyzerServiceClient, times(1)).removeSuggest(projectId);
    verify(logService, times(1)).deleteLogMessageByProject(projectId);
    InOrder inOrder = inOrder(attachmentRepository, projectRepository);
    inOrder.verify(attachmentRepository, times(1)).moveForDeletionByProjectId(projectId);
    inOrder.verify(projectRepository, times(1)).delete(project);

    ArgumentCaptor<ProjectDeletedEvent> eventCaptor =
        ArgumentCaptor.forClass(ProjectDeletedEvent.class);
    verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
    assertThat(eventCaptor.getValue().getUserIds()).containsExactlyElementsOf(userIds);

    assertEquals(response.getResultMessage(),
        "Project with id = '" + project.getId() + "' has been successfully deleted.");
  }

  @Test
  void deleteProjectRemovesLogStorageDocumentsOnlyAfterCommit() {
    Project project = getProjectWithAnalyzerAttributes(1L, false);
    when(issueTypeRepository.getDefaultIssueTypes()).thenReturn(new ArrayList<>());

    TransactionSynchronizationManager.initSynchronization();
    try {
      handler.deleteProject(project);

      verify(projectRepository).delete(project);
      verify(logService, never()).deleteLogMessageByProject(1L);

      TransactionSynchronizationManager.getSynchronizations()
          .forEach(TransactionSynchronization::afterCommit);
      verify(logService).deleteLogMessageByProject(1L);
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  @Test
  void deleteProjectKeepsLogStorageDocumentsAfterRollback() {
    Project project = getProjectWithAnalyzerAttributes(1L, false);
    when(issueTypeRepository.getDefaultIssueTypes()).thenReturn(new ArrayList<>());

    TransactionSynchronizationManager.initSynchronization();
    try {
      handler.deleteProject(project);

      TransactionSynchronizationManager.getSynchronizations()
          .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
      verify(logService, never()).deleteLogMessageByProject(1L);
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  private Project getProjectWithAnalyzerAttributes(Long projectId, boolean indexingRunning) {
    Project project = new Project();
    project.setProjectAttributes(Sets.newHashSet(
        getProjectAttribute(project, getAttribute("analyzer.isAutoAnalyzerEnabled"), "false"),
        getProjectAttribute(project, getAttribute("analyzer.minDocFreq"), "7"),
        getProjectAttribute(project, getAttribute("analyzer.minTermFreq"), "2"),
        getProjectAttribute(project, getAttribute("analyzer.minShouldMatch"), "80"),
        getProjectAttribute(project, getAttribute("analyzer.numberOfLogLines"), "5"),
        getProjectAttribute(project, getAttribute("analyzer.indexingRunning"),
            String.valueOf(indexingRunning))
    ));
    project.setId(projectId);
    return project;
  }

  private ProjectAttribute getProjectAttribute(Project project, Attribute attribute, String value) {
    return new ProjectAttribute().withProject(project).withAttribute(attribute).withValue(value);
  }

  private Attribute getAttribute(String name) {
    Attribute attribute = new Attribute();
    attribute.setName(name);
    return attribute;
  }
}
