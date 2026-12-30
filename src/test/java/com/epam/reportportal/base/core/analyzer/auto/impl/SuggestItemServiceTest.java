package com.epam.reportportal.base.core.analyzer.auto.impl;

import static com.epam.reportportal.base.ReportPortalUserUtil.getRpUser;
import static com.epam.reportportal.base.infrastructure.persistence.entity.enums.LogLevel.ERROR_INT;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.anyList;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.analyzer.auto.client.AnalyzerServiceClient;
import com.epam.reportportal.base.core.analyzer.auto.client.model.SuggestInfo;
import com.epam.reportportal.base.core.analyzer.auto.client.model.SuggestRq;
import com.epam.reportportal.base.core.item.impl.LaunchAccessValidator;
import com.epam.reportportal.base.core.item.validator.state.TestItemValidator;
import com.epam.reportportal.base.core.launch.GetLaunchHandler;
import com.epam.reportportal.base.core.launch.cluster.GetClusterHandler;
import com.epam.reportportal.base.core.log.LogService;
import com.epam.reportportal.base.core.project.GetProjectHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.cluster.Cluster;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItemResults;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.log.LogFull;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.OperationCompletionRS;
import com.epam.reportportal.base.ws.converter.converters.LogConverter;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;

class SuggestItemServiceTest {

  private final AnalyzerServiceClient analyzerServiceClient = mock(AnalyzerServiceClient.class);

  private final GetProjectHandler getProjectHandler = mock(GetProjectHandler.class);
  private final GetLaunchHandler getLaunchHandler = mock(GetLaunchHandler.class);
  private final GetClusterHandler getClusterHandler = mock(GetClusterHandler.class);

  private final LaunchAccessValidator launchAccessValidator = mock(LaunchAccessValidator.class);

  private final TestItemRepository testItemRepository = mock(TestItemRepository.class);
  private final LaunchRepository launchRepository = mock(LaunchRepository.class);
  private final LogRepository logRepository = mock(LogRepository.class);
  private final LogService logService = mock(LogService.class);

  private final TestItemValidator testItemValidator = mock(TestItemValidator.class);
  private final LogConverter logConverter = mock(LogConverter.class);
  private final List<TestItemValidator> validators = List.of(testItemValidator);

  private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);

  private final SuggestItemService suggestItemService = new SuggestItemService(
      analyzerServiceClient,
      getProjectHandler,
      getLaunchHandler,
      getClusterHandler,
      launchAccessValidator,
      testItemRepository,
      launchRepository,
      logRepository,
      logService,
      logConverter,
      validators,
      transactionManager
  );

  @Test
  void suggestItems() {
    final ReportPortalUser rpUser = getRpUser("owner", UserRole.USER, OrganizationRole.MEMBER, ProjectRole.VIEWER, 1L);
    final Project project = new Project();
    project.setId(1L);
    project.setKey("default");

    TestItem testItem = new TestItem();
    testItem.setItemId(1L);
    testItem.setLaunchId(1L);

    TestItem relevantItem = getRelevantItem();

    Launch launch = new Launch();
    launch.setId(1L);
    launch.setProjectId(1L);

    final LogFull logFull = new LogFull();

    SuggestInfo suggestInfo = new SuggestInfo();
    suggestInfo.setRelevantItem(2L);

    when(testItemRepository.findById(1L)).thenReturn(Optional.of(testItem));
    when(testItemValidator.validate(any(TestItem.class))).thenReturn(true);
    when(testItemRepository.findById(2L)).thenReturn(Optional.of(relevantItem));
    when(getLaunchHandler.get(testItem.getLaunchId())).thenReturn(launch);
    when(getProjectHandler.get(any(MembershipDetails.class))).thenReturn(project);
    when(logService.findAllUnderTestItemByLaunchIdAndTestItemIdsAndLogLevelGte(launch.getId(),
        Collections.singletonList(testItem.getItemId()),
        ERROR_INT
    )).thenReturn(Collections.singletonList(logFull));

    when(analyzerServiceClient.searchSuggests(any(SuggestRq.class))).thenReturn(
        Collections.singletonList(suggestInfo));

    final List<SuggestedItem> suggestedItems = suggestItemService.suggestItems(1L,
        MembershipDetails.builder()
            .withProjectId(1L)
            .withProjectRole(ProjectRole.VIEWER)
            .build(),
        rpUser
    );

    Assertions.assertEquals(1, suggestedItems.size());

    InOrder order = inOrder(transactionManager, analyzerServiceClient);
    order.verify(transactionManager).getTransaction(any());
    order.verify(transactionManager).commit(any());
    order.verify(analyzerServiceClient).searchSuggests(any(SuggestRq.class));
    order.verify(transactionManager).getTransaction(any());
    order.verify(transactionManager).commit(any());

  }

  @Test
  void suggestRemovedItems() {
    final ReportPortalUser rpUser = getRpUser("owner", UserRole.USER, OrganizationRole.MEMBER, ProjectRole.VIEWER, 1L);
    final Project project = new Project();
    project.setId(1L);
    project.setKey("default");

    TestItem testItem = new TestItem();
    testItem.setItemId(1L);
    testItem.setLaunchId(1L);

    Launch launch = new Launch();
    launch.setProjectId(1L);
    launch.setId(1L);

    SuggestInfo suggestInfo = new SuggestInfo();
    suggestInfo.setRelevantItem(2L);

    when(testItemRepository.findById(1L)).thenReturn(Optional.of(testItem));
    when(testItemValidator.validate(any(TestItem.class))).thenReturn(true);
    when(getLaunchHandler.get(testItem.getLaunchId())).thenReturn(launch);
    when(getProjectHandler.get(any(MembershipDetails.class))).thenReturn(project);
    when(testItemRepository.findById(2L)).thenReturn(Optional.empty());

    when(analyzerServiceClient.searchSuggests(any(SuggestRq.class))).thenReturn(
        Collections.singletonList(suggestInfo));

    final List<SuggestedItem> suggestedItems = suggestItemService.suggestItems(1L,
        MembershipDetails.builder().withProjectId(1L)
            .withProjectRole(ProjectRole.VIEWER).build(),
        rpUser
    );

    Assertions.assertTrue(suggestedItems.isEmpty());

  }

  @Test
  void showThrowExceptionWhenNotValid() {
    final ReportPortalUser rpUser = getRpUser("owner", UserRole.USER, OrganizationRole.MEMBER, ProjectRole.VIEWER, 1L);

    TestItem testItem = new TestItem();
    testItem.setItemId(1L);

    when(testItemRepository.findById(1L)).thenReturn(Optional.of(testItem));
    when(testItemValidator.validate(testItem)).thenReturn(false);
    when(testItemValidator.provide(testItem)).thenReturn("Test item = 1 is a nested step");

    final ReportPortalException exception = Assertions.assertThrows(ReportPortalException.class,
        () -> suggestItemService.suggestItems(1L,
            MembershipDetails.builder().withProjectId(1L)
                .withProjectRole(ProjectRole.VIEWER).build(),
            rpUser
        )
    );

    Assertions.assertEquals(
        "Error in handled Request. Please, check specified parameters: 'Test item = 1 is a nested step'",
        exception.getMessage());
  }

  @Test
  void showThrowExceptionWhenNotFound() {
    final ReportPortalUser rpUser = getRpUser("owner", UserRole.USER, OrganizationRole.MEMBER, ProjectRole.VIEWER, 1L);

    when(testItemRepository.findById(1L)).thenReturn(Optional.empty());

    final ReportPortalException exception = Assertions.assertThrows(ReportPortalException.class,
        () -> suggestItemService.suggestItems(1L,
            MembershipDetails.builder().withProjectId(1L)
                .withProjectRole(ProjectRole.VIEWER).build(),
            rpUser
        )
    );

    Assertions.assertEquals("Test Item '1' not found. Did you use correct Test Item ID?",
        exception.getMessage());
  }

  @Test
  void suggestClusterItems() {
    final ReportPortalUser rpUser = getRpUser("owner", UserRole.USER, OrganizationRole.MEMBER, ProjectRole.VIEWER, 1L);
    final Project project = new Project();
    project.setId(1L);
    project.setKey("default");

    final Cluster cluster = new Cluster();
    cluster.setId(1L);
    cluster.setProjectId(1L);
    cluster.setLaunchId(1L);

    TestItem relevantItem = getRelevantItem();

    Launch launch = new Launch();
    launch.setProjectId(1L);
    launch.setId(1L);

    final LogFull logFull = new LogFull();

    SuggestInfo suggestInfo = new SuggestInfo();
    suggestInfo.setRelevantItem(2L);

    when(getClusterHandler.getById(1L)).thenReturn(cluster);
    when(testItemRepository.findById(2L)).thenReturn(Optional.of(relevantItem));
    when(getLaunchHandler.get(cluster.getLaunchId())).thenReturn(launch);
    when(getProjectHandler.get(any(MembershipDetails.class))).thenReturn(project);
    when(logService.findAllUnderTestItemByLaunchIdAndTestItemIdsAndLogLevelGte(launch.getId(),
        Collections.singletonList(relevantItem.getItemId()),
        ERROR_INT
    )).thenReturn(Collections.singletonList(logFull));

    when(analyzerServiceClient.searchSuggests(any(SuggestRq.class))).thenReturn(
        Collections.singletonList(suggestInfo));

    final List<SuggestedItem> suggestedItems =
        suggestItemService.suggestClusterItems(1L, MembershipDetails.builder()
                .withProjectId(1L)
                .withProjectRole(ProjectRole.VIEWER).build(),
            rpUser
        );

    Assertions.assertEquals(1, suggestedItems.size());

  }

  @Test
  void handleSuggestChoice() {
    final OperationCompletionRS operationCompletionRS = suggestItemService.handleSuggestChoice(
        new ArrayList<>(), MembershipDetails.builder().withProjectId(1L).build());
    verify(analyzerServiceClient, times(1)).handleSuggestChoice(anyList());
    Assertions.assertEquals("User choice of suggested item was sent for handling to ML",
        operationCompletionRS.getResultMessage());
  }

  @Test
  void handleSuggestChoiceForcesProjectId() {
    final MembershipDetails membership = MembershipDetails.builder().withProjectId(1L).build();
    final SuggestInfo info = new SuggestInfo();
    info.setProject(99L);
    info.setTestItem(10L);
    info.setRelevantItem(11L);
    final TestItem first = new TestItem();
    first.setItemId(10L);
    final TestItem second = new TestItem();
    second.setItemId(11L);
    when(testItemRepository.findAllByItemIdInAndProjectId(any(), eq(1L))).thenReturn(
        List.of(first, second));

    suggestItemService.handleSuggestChoice(List.of(info), membership);

    Assertions.assertEquals(1L, info.getProject());
    verify(analyzerServiceClient, times(1)).handleSuggestChoice(List.of(info));
  }

  @Test
  void handleSuggestChoiceRejectsItemsOfAnotherProject() {
    final MembershipDetails membership = MembershipDetails.builder().withProjectId(1L).build();
    final SuggestInfo info = new SuggestInfo();
    info.setTestItem(10L);
    info.setRelevantItem(11L);
    final TestItem own = new TestItem();
    own.setItemId(10L);
    when(testItemRepository.findAllByItemIdInAndProjectId(any(), eq(1L))).thenReturn(
        List.of(own));

    Assertions.assertThrows(ReportPortalException.class,
        () -> suggestItemService.handleSuggestChoice(List.of(info), membership));
    verify(analyzerServiceClient, never()).handleSuggestChoice(anyList());
  }

  @Test
  void handleSuggestChoiceAcceptsLaunchAndLogsOfOwnProject() {
    final MembershipDetails membership = MembershipDetails.builder().withProjectId(1L).build();
    final SuggestInfo info = new SuggestInfo();
    info.setLaunchId(5L);
    info.setTestItemLogId(6L);
    info.setRelevantLogId(7L);
    when(launchRepository.findIdsByIdInAndProjectId(any(), eq(1L))).thenReturn(java.util.Set.of(5L));
    when(logRepository.findIdsByIdInAndProjectId(any(), eq(1L))).thenReturn(java.util.Set.of(6L, 7L));

    suggestItemService.handleSuggestChoice(List.of(info), membership);

    verify(analyzerServiceClient, times(1)).handleSuggestChoice(List.of(info));
    verify(logRepository, times(1)).findIdsByIdInAndProjectId(any(), eq(1L));
    verify(testItemRepository, never()).findAllByItemIdInAndProjectId(any(), any());
  }

  @Test
  void handleSuggestChoiceRejectsLaunchOfAnotherProject() {
    final MembershipDetails membership = MembershipDetails.builder().withProjectId(1L).build();
    final SuggestInfo info = new SuggestInfo();
    info.setLaunchId(5L);
    when(launchRepository.findIdsByIdInAndProjectId(any(), eq(1L))).thenReturn(java.util.Set.of());

    Assertions.assertThrows(ReportPortalException.class,
        () -> suggestItemService.handleSuggestChoice(List.of(info), membership));
    verify(analyzerServiceClient, never()).handleSuggestChoice(anyList());
  }

  @Test
  void handleSuggestChoiceRejectsLogsOfAnotherProject() {
    final MembershipDetails membership = MembershipDetails.builder().withProjectId(1L).build();
    final SuggestInfo info = new SuggestInfo();
    info.setTestItemLogId(6L);
    info.setRelevantLogId(7L);
    when(logRepository.findIdsByIdInAndProjectId(any(), eq(1L))).thenReturn(java.util.Set.of(6L));

    Assertions.assertThrows(ReportPortalException.class,
        () -> suggestItemService.handleSuggestChoice(List.of(info), membership));
    verify(analyzerServiceClient, never()).handleSuggestChoice(anyList());
  }

  private TestItem getRelevantItem() {

    TestItem relevantItem = new TestItem();
    relevantItem.setItemId(2L);

    TestItemResults relevantItemRes = new TestItemResults();
    relevantItemRes.setEndTime(Instant.now());

    relevantItem.setItemResults(relevantItemRes);

    return relevantItem;
  }
}
