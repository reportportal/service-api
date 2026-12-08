package com.epam.reportportal.base.core.log.impl;

import static com.epam.reportportal.base.OrganizationUtil.TEST_PROJECT_KEY;
import static com.epam.reportportal.base.ReportPortalUserUtil.getRpUser;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.LogCriteriaConstant.CRITERIA_ITEM_LAUNCH_ID;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.TestItemCriteriaConstant.CRITERIA_PATH;
import static com.epam.reportportal.base.util.TestProjectExtractor.extractProjectDetails;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.commons.querygen.LogFilterPreparator;
import com.epam.reportportal.base.core.item.TestItemService;
import com.epam.reportportal.base.core.log.GetLogHandler;
import com.epam.reportportal.base.core.log.LogService;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.ConvertibleCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Queryable;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.log.Log;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.persistence.service.LogTypeResolver;
import com.epam.reportportal.base.ws.converter.converters.LogConverter;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/**
 * @author <a href="mailto:ivan_budayeu@epam.com">Ivan Budayeu</a>
 */
class GetLogHandlerTest {

  private final LogRepository logRepository = mock(LogRepository.class);

  private final LogService logService = mock(LogService.class);

  private final TestItemRepository testItemRepository = mock(TestItemRepository.class);

  private final TestItemService testItemService = mock(TestItemService.class);

  private final LogConverter logConverter = mock(LogConverter.class);
  private final LogFilterPreparator logFilterPreparator = mock(LogFilterPreparator.class);
  private final LogTypeResolver logTypeResolver = mock(LogTypeResolver.class);
  private final LogSearchCollector logSearchCollector = mock(LogSearchCollector.class);

  private final GetLogHandler getLogHandler = new GetLogHandlerImpl(logRepository, logService,
      testItemRepository, testItemService, logConverter, logFilterPreparator, logTypeResolver, logSearchCollector);

  @Test
  void getLogs() {

    Long projectId = 1L;
    ReportPortalUser user = getRpUser("user", UserRole.USER, OrganizationRole.MANAGER, ProjectRole.EDITOR,
        projectId);

    String wrongPath = "1";
    Filter idFilter = Filter.builder()
        .withTarget(Log.class)
        .withCondition(FilterCondition.builder()
            .withSearchCriteria(CRITERIA_PATH)
            .withValue(wrongPath)
            .withCondition(Condition.UNDER)
            .build())
        .build();
    Pageable pageable = PageRequest.of(1, 5);

    TestItem testItem = new TestItem();
    testItem.setItemId(3L);
    String correctPath = "1.2.3";
    testItem.setPath(correctPath);
    testItem.setLaunchId(1L);

    Launch launch = new Launch();
    launch.setId(1L);

    when(testItemRepository.findByPath(correctPath)).thenReturn(Optional.of(testItem));
    when(testItemService.getEffectiveLaunch(testItem)).thenReturn(launch);
    when(logFilterPreparator.prepare(any(Filter.class), any(Long.class))).thenAnswer(
        invocation -> invocation.getArgument(0));

    ArgumentCaptor<Queryable> queryableArgumentCaptor = ArgumentCaptor.forClass(Queryable.class);
    when(
        logService.findByFilter(queryableArgumentCaptor.capture(), any(Pageable.class))).thenReturn(
        Page.empty(pageable));

    getLogHandler.getLogs(correctPath, extractProjectDetails(user, TEST_PROJECT_KEY), idFilter,
        pageable);

    Queryable updatedFilter = queryableArgumentCaptor.getValue();

    List<ConvertibleCondition> filterConditions = updatedFilter.getFilterConditions();

    Optional<FilterCondition> launchIdCondition = filterConditions.stream()
        .flatMap(convertibleCondition -> convertibleCondition.getAllConditions().stream())
        .filter(c -> CRITERIA_ITEM_LAUNCH_ID.equals(c.getSearchCriteria()))
        .findFirst();

    Assertions.assertTrue(launchIdCondition.isPresent());
    Assertions.assertEquals(String.valueOf(launch.getId()), launchIdCondition.get().getValue());

    Optional<FilterCondition> underPathCondition = filterConditions.stream()
        .flatMap(convertibleCondition -> convertibleCondition.getAllConditions().stream())
        .filter(c -> CRITERIA_PATH.equals(c.getSearchCriteria()) && Condition.UNDER.equals(
            c.getCondition()))
        .findFirst();

    Assertions.assertTrue(underPathCondition.isPresent());
    Assertions.assertNotEquals(wrongPath, underPathCondition.get().getValue());
    Assertions.assertEquals(correctPath, underPathCondition.get().getValue());
  }

  @Test
  void getPageNumberOfLogFromAnotherProject() {
    ReportPortalUser user = getRpUser("user", UserRole.USER, OrganizationRole.MANAGER,
        ProjectRole.EDITOR, 1L);
    Launch launch = new Launch();
    launch.setId(5L);
    launch.setProjectId(2L);
    Log log = new Log();
    log.setId(7L);
    log.setLaunch(launch);
    when(logRepository.findById(7L)).thenReturn(Optional.of(log));

    Assertions.assertThrows(ReportPortalException.class,
        () -> getLogHandler.getPageNumber(7L, extractProjectDetails(user, TEST_PROJECT_KEY),
            pageNumberFilter(), PageRequest.of(1, 5)));
    verify(logRepository, never()).getPageNumber(any(), any(), any());
    verifyNoInteractions(logService);
  }

  @Test
  void getPageNumberOfItemLogFromAnotherProject() {
    ReportPortalUser user = getRpUser("user", UserRole.USER, OrganizationRole.MANAGER,
        ProjectRole.EDITOR, 1L);
    TestItem testItem = new TestItem();
    testItem.setItemId(3L);
    Launch launch = new Launch();
    launch.setId(5L);
    launch.setProjectId(2L);
    Log log = new Log();
    log.setId(7L);
    log.setTestItem(testItem);
    when(logRepository.findById(7L)).thenReturn(Optional.of(log));
    when(testItemService.getEffectiveLaunch(testItem)).thenReturn(launch);

    Assertions.assertThrows(ReportPortalException.class,
        () -> getLogHandler.getPageNumber(7L, extractProjectDetails(user, TEST_PROJECT_KEY),
            pageNumberFilter(), PageRequest.of(1, 5)));
    verify(logRepository, never()).getPageNumber(any(), any(), any());
    verifyNoInteractions(logService);
  }

  @Test
  void getPageNumberOfLogInProjectDoesNotLoadMessage() {
    ReportPortalUser user = getRpUser("user", UserRole.USER, OrganizationRole.MANAGER,
        ProjectRole.EDITOR, 1L);
    var membershipDetails = extractProjectDetails(user, TEST_PROJECT_KEY);
    Launch launch = new Launch();
    launch.setId(5L);
    launch.setProjectId(membershipDetails.getProjectId());
    Log log = new Log();
    log.setId(7L);
    log.setLaunch(launch);
    Filter filter = pageNumberFilter();
    Pageable pageable = PageRequest.of(1, 5);
    when(logRepository.findById(7L)).thenReturn(Optional.of(log));
    when(logFilterPreparator.prepare(any(Filter.class), any(Long.class))).thenAnswer(
        invocation -> invocation.getArgument(0));
    when(logRepository.getPageNumber(7L, filter, pageable)).thenReturn(3);

    Assertions.assertEquals(3L, getLogHandler.getPageNumber(7L, membershipDetails, filter, pageable));
    verifyNoInteractions(logService);
  }

  private static Filter pageNumberFilter() {
    return Filter.builder().withTarget(Log.class).withCondition(FilterCondition.builder()
        .withSearchCriteria(CRITERIA_PATH).withValue("1").withCondition(Condition.UNDER)
        .build()).build();
  }
}
