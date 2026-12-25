package com.epam.reportportal.base.core.tms.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.tms.dto.TmsExecutionResultLinkParams;
import com.epam.reportportal.base.core.tms.dto.TmsExecutionResultRS;
import com.epam.reportportal.base.core.tms.dto.TmsExecutionResultStepRS;
import com.epam.reportportal.base.core.tms.dto.TmsManualScenarioRS;
import com.epam.reportportal.base.core.tms.dto.TmsTextManualScenarioRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionCommentAttachmentRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionCommentAttachmentRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionCommentRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionCommentRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRS;
import com.epam.reportportal.base.core.tms.dto.UploadAttachmentRS;
import com.epam.reportportal.base.core.tms.mapper.TmsExecutionResultMapper;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseExecutionRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsAttachment;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.util.ProjectExtractor;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.multipart.MultipartFile;

@ExtendWith(MockitoExtension.class)
class TmsExecutionResultServiceImplTest {

  private static final String PROJECT_KEY = "my_project";
  private static final long PROJECT_ID = 1L;
  private static final long LAUNCH_ID = 2L;
  private static final long EXECUTION_ID = 3L;
  private static final long USER_ID = 4L;

  private static final TmsExecutionResultLinkParams LINK =
      new TmsExecutionResultLinkParams(USER_ID, 1_900_000_000L, "signature");

  @Mock
  private TmsExecutionResultLinkService linkService;
  @Mock
  private UserRepository userRepository;
  @Mock
  private ProjectExtractor projectExtractor;
  @Mock
  private TmsManualLaunchService tmsManualLaunchService;
  @Mock
  private TmsAttachmentService tmsAttachmentService;
  @Mock
  private TmsExecutionResultStepsResolver stepsResolver;
  @Mock
  private TmsExecutionResultMapper tmsExecutionResultMapper;
  @Mock
  private TmsTestCaseExecutionRepository tmsTestCaseExecutionRepository;
  @Mock
  private ReportPortalUser user;
  @Mock
  private MultipartFile file;

  @InjectMocks
  private TmsExecutionResultServiceImpl service;

  private MembershipDetails editor;

  @BeforeEach
  void authorizedEditor() {
    editor = membership(OrganizationRole.MEMBER, ProjectRole.EDITOR);
    lenient().when(linkService.verify(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, USER_ID, LINK.getExp(),
            LINK.getSig()))
        .thenReturn(new TmsExecutionResultLinkService.LinkPayload(PROJECT_KEY, LAUNCH_ID,
            EXECUTION_ID, USER_ID, LINK.getExp()));
    lenient().when(userRepository.findReportPortalUser(USER_ID)).thenReturn(Optional.of(user));
    lenient().when(user.isEnabled()).thenReturn(true);
    lenient().when(user.getUserRole()).thenReturn(UserRole.USER);
    lenient().when(projectExtractor.findMembershipDetails(USER_ID, PROJECT_KEY))
        .thenReturn(Optional.of(editor));
    // every requested id is a fresh, still temporary upload of the project unless a test says otherwise
    lenient().when(tmsAttachmentService.findAvailableAttachments(org.mockito.ArgumentMatchers.eq(PROJECT_ID), anyList()))
        .thenAnswer(invocation -> ((List<Long>) invocation.getArgument(1)).stream()
            .map(id -> upload(id, Instant.now())).toList());
  }

  @Test
  void uploadAttachment_ShouldCheckTheExecutionBelongsToTheLaunchBeforeUploading() {
    var uploaded = new UploadAttachmentRS();
    when(tmsAttachmentService.uploadAttachment(PROJECT_ID, file)).thenReturn(uploaded);

    var result = service.uploadAttachment(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK, file);

    assertSame(uploaded, result);
    var order = inOrder(tmsManualLaunchService, tmsAttachmentService);
    order.verify(tmsManualLaunchService).getTestCaseExecution(PROJECT_ID, LAUNCH_ID, EXECUTION_ID);
    order.verify(tmsAttachmentService).uploadAttachment(PROJECT_ID, file);
  }

  @Test
  void getResult_ShouldMapTheExecutionAndAddTheSteps() {
    TmsManualScenarioRS scenario = new TmsTextManualScenarioRS();
    var execution = new TmsTestCaseExecutionRS();
    execution.setManualScenario(scenario);
    var mapped = new TmsExecutionResultRS();
    var steps = List.of(new TmsExecutionResultStepRS(9L, 1, "Open", "Opened"));
    when(tmsManualLaunchService.getTestCaseExecution(PROJECT_ID, LAUNCH_ID, EXECUTION_ID))
        .thenReturn(execution);
    when(tmsExecutionResultMapper.toExecutionResult(execution)).thenReturn(mapped);
    when(stepsResolver.resolve(EXECUTION_ID, scenario)).thenReturn(steps);

    var result = service.getResult(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK);

    assertSame(mapped, result);
    assertEquals(steps, result.getSteps());
  }

  @Test
  void patchResult_ShouldLockThenKeepExistingAttachmentsFirstAndAddNewOnesWithoutDuplicates() {
    var request = request("PASSED", List.of("2", "3"));
    givenCurrentAttachments(1L, 2L);

    service.patchResult(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK, request);

    assertEquals(List.of("1", "2", "3"), sentAttachmentIds());
    var order = inOrder(tmsTestCaseExecutionRepository, tmsManualLaunchService);
    order.verify(tmsTestCaseExecutionRepository).lockById(EXECUTION_ID);
    order.verify(tmsManualLaunchService).getTestCaseExecution(PROJECT_ID, LAUNCH_ID, EXECUTION_ID);
    order.verify(tmsManualLaunchService).patchTestCaseExecution(any(), any(), any(), any(), any());
  }

  @Test
  void patchResult_ShouldSendRequestedIdsWhenNothingIsAttachedYet() {
    var request = request("PASSED", List.of("5"));
    givenCurrentAttachments();

    service.patchResult(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK, request);

    assertEquals(List.of("5"), sentAttachmentIds());
  }

  @Test
  void patchResult_ShouldSendRequestedIdsWhenTheExecutionHasNoCommentYet() {
    var request = request("PASSED", List.of("5"));
    when(tmsManualLaunchService.getTestCaseExecution(PROJECT_ID, LAUNCH_ID, EXECUTION_ID))
        .thenReturn(new TmsTestCaseExecutionRS());

    service.patchResult(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK, request);

    assertEquals(List.of("5"), sentAttachmentIds());
  }

  @Test
  void patchResult_ShouldSendRequestedIdsWhenTheCommentHasNoAttachmentList() {
    var request = request("PASSED", List.of("5"));
    var execution = new TmsTestCaseExecutionRS();
    execution.setExecutionComment(new TmsTestCaseExecutionCommentRS());
    when(tmsManualLaunchService.getTestCaseExecution(PROJECT_ID, LAUNCH_ID, EXECUTION_ID))
        .thenReturn(execution);

    service.patchResult(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK, request);

    assertEquals(List.of("5"), sentAttachmentIds());
  }

  @Test
  void patchResult_ShouldOnlyLookUpTheAttachmentsThatAreNotAttachedYet() {
    var request = request("PASSED", List.of("1", "2"));
    givenCurrentAttachments(1L);

    service.patchResult(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK, request);

    verify(tmsAttachmentService).findAvailableAttachments(PROJECT_ID, List.of(2L));
  }

  @Test
  void patchResult_ShouldNotLookUpAttachmentsThatAreAllAttachedAlready() {
    var request = request("PASSED", List.of("1"));
    givenCurrentAttachments(1L);

    service.patchResult(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK, request);

    verify(tmsAttachmentService, never()).findAvailableAttachments(any(), any());
  }

  @Test
  void patchResult_ShouldRejectAnAttachmentThatIsAlreadyPermanentElsewhere() {
    var request = request("PASSED", List.of("9"));
    givenCurrentAttachments();
    when(tmsAttachmentService.findAvailableAttachments(PROJECT_ID, List.of(9L)))
        .thenReturn(List.of(upload(9L, null)));

    assertRejectedAfterLocking(request);
  }

  @Test
  void patchResult_ShouldRejectAMissingOrForeignAttachmentWithTheSameError() {
    var request = request("PASSED", List.of("9"));
    givenCurrentAttachments();
    when(tmsAttachmentService.findAvailableAttachments(PROJECT_ID, List.of(9L))).thenReturn(List.of());

    assertRejectedAfterLocking(request);
  }

  @Test
  void patchResult_ShouldKeepExistingAttachmentsWhenRequestListIsEmpty() {
    var request = request("FAILED", List.of());
    givenCurrentAttachments(7L);

    service.patchResult(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK, request);

    assertEquals(List.of("7"), sentAttachmentIds());
  }

  @Test
  void patchResult_ShouldNotReadOrLockWhenRequestHasNoAttachments() {
    var request = request("PASSED", null);

    service.patchResult(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK, request);

    verifyNoInteractions(tmsTestCaseExecutionRepository);
    verify(tmsManualLaunchService, never()).getTestCaseExecution(any(), any(), any());
    var sent = sentRequest();
    assertNull(sent.getExecutionComment().getAttachments());
    assertEquals("done", sent.getExecutionComment().getComment());
  }

  @Test
  void patchResult_WithoutComment_ShouldNotReadOrLock() {
    var request = new TmsTestCaseExecutionRQ();
    request.setStatus("SKIPPED");

    service.patchResult(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK, request);

    verifyNoInteractions(tmsTestCaseExecutionRepository);
    verify(tmsManualLaunchService, never()).getTestCaseExecution(any(), any(), any());
    verify(tmsManualLaunchService).patchTestCaseExecution(editor, LAUNCH_ID, EXECUTION_ID, request,
        user);
  }

  @ParameterizedTest
  @ValueSource(strings = {"TO_RUN", "IN_PROGRESS", "BLOCKED", "nonsense"})
  void patchResult_ShouldRejectStatusesOtherThanFinalOnes(String status) {
    var request = request(status, List.of("1"));

    assertBadRequest(request);
  }

  @Test
  void patchResultShouldRejectTheTimesOfAPastResult() {
    var withStart = request("PASSED", null);
    withStart.setStartTime(Instant.parse("2025-03-01T10:00:00Z"));
    var withEnd = request("PASSED", null);
    withEnd.setEndTime(Instant.parse("2025-03-01T10:07:00Z"));

    assertBadRequest(withStart);
    assertBadRequest(withEnd);
  }

  @Test
  void patchResult_ShouldRejectMissingStatus() {
    assertBadRequest(new TmsTestCaseExecutionRQ());
  }

  @Test
  void patchResult_ShouldRejectEmptyExecutionComment() {
    var request = new TmsTestCaseExecutionRQ();
    request.setStatus("PASSED");
    request.setExecutionComment(new TmsTestCaseExecutionCommentRQ());

    assertBadRequest(request);
  }

  @ParameterizedTest
  @ValueSource(strings = {"abc", "", " ", "1.5", "-1", "12345678901234567890"})
  void patchResult_ShouldRejectAttachmentIdsThatAreNotNumbers(String id) {
    var request = request("PASSED", List.of(id));

    assertBadRequest(request);
  }

  @Test
  void patchResult_ShouldRejectNullAttachmentElementsAndIds() {
    var withNullElement = request("PASSED", null);
    withNullElement.getExecutionComment().setAttachments(
        Arrays.asList(new TmsTestCaseExecutionCommentAttachmentRQ("1"), null));
    var withNullId = request("PASSED", null);
    withNullId.getExecutionComment().setAttachments(
        List.of(new TmsTestCaseExecutionCommentAttachmentRQ()));

    assertBadRequest(withNullElement);
    assertBadRequest(withNullId);
  }

  @Test
  void anyOperation_ShouldFailWhenTheLinkIsInvalid() {
    var invalid = new ReportPortalException(ErrorType.ACCESS_DENIED, "bad link");
    when(linkService.verify(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, USER_ID, LINK.getExp(),
        LINK.getSig())).thenThrow(invalid);

    var request = request("PASSED", List.of("1"));
    assertSame(invalid, assertThrows(ReportPortalException.class,
        () -> service.patchResult(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK, request)));
    assertSame(invalid, assertThrows(ReportPortalException.class,
        () -> service.getResult(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK)));
    assertSame(invalid, assertThrows(ReportPortalException.class,
        () -> service.uploadAttachment(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK, file)));

    verifyNoInteractions(tmsManualLaunchService, tmsAttachmentService);
  }

  @Test
  void anyOperation_ShouldBeDeniedWhenTheIssuerIsDisabled() {
    when(user.isEnabled()).thenReturn(false);

    assertAccessDenied();
  }

  @Test
  void anyOperation_ShouldBeDeniedWhenTheIssuerIsGone() {
    when(userRepository.findReportPortalUser(USER_ID)).thenReturn(Optional.empty());

    assertAccessDenied();
  }

  @Test
  void anyOperation_ShouldBeDeniedWhenTheIssuerIsOnlyAViewer() {
    when(projectExtractor.findMembershipDetails(USER_ID, PROJECT_KEY)).thenReturn(
        Optional.of(membership(OrganizationRole.MEMBER, ProjectRole.VIEWER)));

    assertAccessDenied();
  }

  @Test
  void anyOperation_ShouldBeDeniedWhenTheIssuerLeftTheProject() {
    when(projectExtractor.findMembershipDetails(USER_ID, PROJECT_KEY)).thenReturn(Optional.empty());

    assertAccessDenied();
  }

  @Test
  void getResult_ShouldBeAllowedForAnOrganizationManagerWhoIsOnlyAViewer() {
    when(projectExtractor.findMembershipDetails(USER_ID, PROJECT_KEY)).thenReturn(
        Optional.of(membership(OrganizationRole.MANAGER, ProjectRole.VIEWER)));
    when(tmsManualLaunchService.getTestCaseExecution(PROJECT_ID, LAUNCH_ID, EXECUTION_ID))
        .thenReturn(new TmsTestCaseExecutionRS());
    when(tmsExecutionResultMapper.toExecutionResult(any())).thenReturn(new TmsExecutionResultRS());

    service.getResult(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK);

    verify(tmsManualLaunchService).getTestCaseExecution(PROJECT_ID, LAUNCH_ID, EXECUTION_ID);
  }

  @Test
  void getResult_ShouldBeAllowedForAnAdministrator() {
    when(user.getUserRole()).thenReturn(UserRole.ADMINISTRATOR);
    when(projectExtractor.extractProjectDetailsAdmin(PROJECT_KEY)).thenReturn(
        membership(OrganizationRole.MEMBER, ProjectRole.VIEWER));
    when(tmsManualLaunchService.getTestCaseExecution(PROJECT_ID, LAUNCH_ID, EXECUTION_ID))
        .thenReturn(new TmsTestCaseExecutionRS());
    when(tmsExecutionResultMapper.toExecutionResult(any())).thenReturn(new TmsExecutionResultRS());

    service.getResult(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK);

    verify(tmsManualLaunchService).getTestCaseExecution(PROJECT_ID, LAUNCH_ID, EXECUTION_ID);
  }

  private void assertAccessDenied() {
    var request = request("PASSED", List.of("1"));
    for (Runnable operation : List.<Runnable>of(
        () -> service.getResult(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK),
        () -> service.patchResult(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK, request),
        () -> service.uploadAttachment(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK, file))) {
      var exception = assertThrows(ReportPortalException.class, operation::run);
      assertEquals(ErrorType.ACCESS_DENIED, exception.getErrorType());
    }
    verifyNoInteractions(tmsManualLaunchService, tmsAttachmentService, tmsTestCaseExecutionRepository);
  }

  private void assertBadRequest(TmsTestCaseExecutionRQ request) {
    var exception = assertThrows(ReportPortalException.class,
        () -> service.patchResult(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK, request));
    assertEquals(ErrorType.BAD_REQUEST_ERROR, exception.getErrorType());
    verify(tmsManualLaunchService, never()).patchTestCaseExecution(any(), any(), any(), any(), any());
    verifyNoInteractions(tmsTestCaseExecutionRepository);
  }

  private void assertRejectedAfterLocking(TmsTestCaseExecutionRQ request) {
    var exception = assertThrows(ReportPortalException.class,
        () -> service.patchResult(PROJECT_KEY, LAUNCH_ID, EXECUTION_ID, LINK, request));
    assertEquals(ErrorType.BAD_REQUEST_ERROR, exception.getErrorType());
    verify(tmsManualLaunchService, never()).patchTestCaseExecution(any(), any(), any(), any(), any());
  }

  private void givenCurrentAttachments(Long... attachmentIds) {
    var comment = new TmsTestCaseExecutionCommentRS();
    comment.setAttachments(Arrays.stream(attachmentIds)
        .map(id -> TmsTestCaseExecutionCommentAttachmentRS.builder().id(id).build()).toList());
    var execution = new TmsTestCaseExecutionRS();
    execution.setExecutionComment(comment);
    when(tmsManualLaunchService.getTestCaseExecution(PROJECT_ID, LAUNCH_ID, EXECUTION_ID))
        .thenReturn(execution);
  }

  private TmsTestCaseExecutionRQ sentRequest() {
    var captor = ArgumentCaptor.forClass(TmsTestCaseExecutionRQ.class);
    verify(tmsManualLaunchService).patchTestCaseExecution(any(), any(), any(), captor.capture(), any());
    return captor.getValue();
  }

  private List<String> sentAttachmentIds() {
    return sentRequest().getExecutionComment().getAttachments().stream()
        .map(TmsTestCaseExecutionCommentAttachmentRQ::getId).toList();
  }

  private static TmsAttachment upload(Long id, Instant expiresAt) {
    var attachment = new TmsAttachment();
    attachment.setId(id);
    attachment.setProjectId(PROJECT_ID);
    attachment.setExpiresAt(expiresAt);
    return attachment;
  }

  private static MembershipDetails membership(OrganizationRole orgRole, ProjectRole projectRole) {
    var membership = new MembershipDetails();
    membership.setProjectId(PROJECT_ID);
    membership.setProjectKey(PROJECT_KEY);
    membership.setOrgRole(orgRole);
    membership.setProjectRole(projectRole);
    return membership;
  }

  private static TmsTestCaseExecutionRQ request(String status, List<String> attachmentIds) {
    var attachments = attachmentIds == null ? null : attachmentIds.stream()
        .map(TmsTestCaseExecutionCommentAttachmentRQ::new).toList();
    var request = new TmsTestCaseExecutionRQ();
    request.setStatus(status);
    request.setExecutionComment(new TmsTestCaseExecutionCommentRQ("done", attachments));
    return request;
  }
}
