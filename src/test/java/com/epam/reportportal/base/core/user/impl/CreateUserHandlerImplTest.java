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

package com.epam.reportportal.base.core.user.impl;

import static com.epam.reportportal.base.ReportPortalUserUtil.getRpUser;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static com.epam.reportportal.base.core.user.impl.CreateUserHandlerImpl.EMAIL_HAS_BEEN_SENT;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.api.model.InstanceRole;
import com.epam.reportportal.api.model.NewUserRequest;
import com.epam.reportportal.base.core.events.domain.UserCreatedEvent;
import com.epam.reportportal.base.core.user.PasswordPolicyService;
import com.epam.reportportal.base.core.user.UserMutationService;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.RestorePasswordBidRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.RestorePasswordBid;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserType;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.user.ResetPasswordRQ;
import com.epam.reportportal.base.model.user.RestorePasswordRQ;
import com.epam.reportportal.base.util.email.EmailService;
import com.epam.reportportal.base.util.email.MailServiceFactory;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * @author <a href="mailto:ihar_kahadouski@epam.com">Ihar Kahadouski</a>
 */
@ExtendWith(MockitoExtension.class)
class CreateUserHandlerImplTest {

  @Mock
  private UserRepository userRepository;

  @Mock
  private UserMutationService userMutationService;

  @Mock
  private PasswordPolicyService passwordPolicyService;

  @Mock
  private RestorePasswordBidRepository restorePasswordBidRepository;

  @Mock
  private MailServiceFactory emailServiceFactory;

  @Mock
  private EmailService emailService;

  @Mock
  private ThreadPoolTaskExecutor emailExecutorService;

  @Mock
  private ApplicationEventPublisher eventPublisher;

  @InjectMocks
  private CreateUserHandlerImpl handler;

  @BeforeEach
  void setUp() {
    ReflectionTestUtils.setField(handler, "restorePasswordBidTtl", Duration.ofHours(24));
    ReflectionTestUtils.setField(handler, "restorePasswordCooldown", Duration.ofSeconds(60));
  }

  @Test
  void createWithoutNotificationSavesTheUserAndPublishesTheEventButSendsNoMail() {
    NewUserRequest request = new NewUserRequest("Demo.Person@Example.com", "Demo Person", InstanceRole.USER,
        NewUserRequest.AccountTypeEnum.INTERNAL, "demo-kit:person", null, true);
    when(userMutationService.normalizeAndValidateEmail("Demo.Person@Example.com"))
        .thenReturn("demo.person@example.com");

    handler.createUserWithoutNotification(request,
        getRpUser("admin", UserRole.ADMINISTRATOR, OrganizationRole.MANAGER, ProjectRole.EDITOR, 1L));

    ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
    verify(userMutationService).checkEmailUniqueness("demo.person@example.com");
    verify(userRepository).save(saved.capture());
    assertEquals("demo.person@example.com", saved.getValue().getEmail());
    assertEquals("demo-kit:person", saved.getValue().getExternalId());
    assertNull(saved.getValue().getPassword());
    verify(eventPublisher).publishEvent(isA(UserCreatedEvent.class));
    verifyNoInteractions(emailExecutorService, emailServiceFactory, passwordPolicyService);
  }

  @Test
  void createWithNotificationQueuesTheMail() {
    NewUserRequest request = new NewUserRequest("person@example.com", "Person", InstanceRole.USER,
        NewUserRequest.AccountTypeEnum.INTERNAL, null, null, true);
    when(userMutationService.normalizeAndValidateEmail("person@example.com")).thenReturn("person@example.com");

    handler.createUser(request,
        getRpUser("admin", UserRole.ADMINISTRATOR, OrganizationRole.MANAGER, ProjectRole.EDITOR, 1L),
        "http://localhost");

    verify(eventPublisher).publishEvent(isA(UserCreatedEvent.class));
    verify(emailExecutorService).execute(any(Runnable.class));
  }

  @Test
  void createByAdminUserAlreadyExists() {
    final ReportPortalUser rpUser =
        getRpUser("new_user@example.com", UserRole.ADMINISTRATOR, OrganizationRole.MANAGER,
            ProjectRole.EDITOR, 1L);

    when(userMutationService.normalizeAndValidateEmail("new_user@example.com"))
        .thenReturn("new_user@example.com");
    doThrow(new ReportPortalException(ErrorType.USER_ALREADY_EXISTS, "new_user@example.com"))
        .when(userMutationService).checkEmailUniqueness("new_user@example.com");

    var request = new NewUserRequest();
    request.setEmail("new_user@example.com");
    final ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> handler.createUser(request, rpUser, "url")
    );
    assertEquals(
        "User with 'new_user@example.com' already exists. You couldn't create the duplicate.",
        exception.getMessage()
    );
  }

  @Test
  void createByAdminWithIncorrectEmail() {
    final ReportPortalUser rpUser =
        getRpUser("admin", UserRole.ADMINISTRATOR, OrganizationRole.MANAGER, ProjectRole.EDITOR,
            1L);

    when(userMutationService.normalizeAndValidateEmail("incorrect.email"))
        .thenThrow(
            new ReportPortalException(ErrorType.BAD_REQUEST_ERROR, "wrong email: incorrect.email"));

    var request = new NewUserRequest();
    request.setEmail("incorrect.email");
    final ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> handler.createUser(request, rpUser, "url")
    );
    assertEquals(
        "Error in handled Request. Please, check specified parameters: 'wrong email: incorrect.email'",
        exception.getMessage()
    );
  }

  @Test
  void createByAdminWithExistedEmail() {
    final ReportPortalUser rpUser =
        getRpUser("admin", UserRole.ADMINISTRATOR, OrganizationRole.MANAGER, ProjectRole.EDITOR,
            1L);

    when(userMutationService.normalizeAndValidateEmail("correct@domain.com"))
        .thenReturn("correct@domain.com");
    doThrow(new ReportPortalException(ErrorType.USER_ALREADY_EXISTS, "correct@domain.com"))
        .when(userMutationService).checkEmailUniqueness("correct@domain.com");

    var request = new NewUserRequest();
    request.setEmail("correct@domain.com");
    final ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> handler.createUser(request, rpUser, "url")
    );
    assertEquals(
        "User with 'correct@domain.com' already exists. You couldn't create the duplicate.",
        exception.getMessage()
    );
  }

  @Test
  void createByAdminWithExistedEmailUppercase() {
    final ReportPortalUser rpUser =
        getRpUser("admin", UserRole.ADMINISTRATOR, OrganizationRole.MANAGER, ProjectRole.EDITOR,
            1L);

    when(userMutationService.normalizeAndValidateEmail("CORRECT@domain.com"))
        .thenReturn("correct@domain.com");
    doThrow(new ReportPortalException(ErrorType.USER_ALREADY_EXISTS, "correct@domain.com"))
        .when(userMutationService).checkEmailUniqueness("correct@domain.com");

    var request = new NewUserRequest();
    request.setEmail("CORRECT@domain.com");
    final ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> handler.createUser(request, rpUser, "url")
    );
    assertEquals(
        "User with 'correct@domain.com' already exists. You couldn't create the duplicate.",
        exception.getMessage()
    );
  }

  @Test
  void createByAdminWhenPasswordViolatesPolicyShouldThrow() {
    final ReportPortalUser rpUser =
        getRpUser("admin", UserRole.ADMINISTRATOR, OrganizationRole.MANAGER, ProjectRole.EDITOR,
            1L);

    when(userMutationService.normalizeAndValidateEmail("new_user@example.com"))
        .thenReturn("new_user@example.com");
    doThrow(new ReportPortalException(ErrorType.INCORRECT_REQUEST,
        "[Field 'password' should be at least 12 characters long.]"))
        .when(passwordPolicyService).validate("Pass123+");

    var request = new NewUserRequest();
    request.setEmail("new_user@example.com");
    request.setPassword("Pass123+");

    final ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> handler.createUser(request, rpUser, "url")
    );
    assertEquals(
        "Incorrect Request. [Field 'password' should be at least 12 characters long.]",
        exception.getMessage()
    );
    verify(passwordPolicyService).validate("Pass123+");
  }

  @Test
  void resetPasswordWhenValidShouldUpdatePasswordAndRevokeTokens() {
    var bid = new RestorePasswordBid();
    bid.setUuid("bid-uuid");
    bid.setEmail("user@example.com");
    bid.setLastModifiedDate(Instant.now());

    var user = new User();
    user.setEmail("user@example.com");
    user.setUserType(UserType.INTERNAL);

    when(restorePasswordBidRepository.findById("bid-uuid")).thenReturn(Optional.of(bid));
    when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.of(user));

    var request = new ResetPasswordRQ();
    request.setUuid("bid-uuid");
    request.setPassword("newPassword123!");

    handler.resetPassword(request);

    verify(userMutationService).updatePassword(eq(user), eq("newPassword123!"));
    verify(userRepository).save(user);
    verify(restorePasswordBidRepository).deleteById("bid-uuid");
  }

  @Test
  void restorePasswordForUnknownEmailShouldReturnGenericMessage() {
    when(userRepository.findByEmail("unknown@example.com")).thenReturn(Optional.empty());

    var rs = handler.createRestorePasswordBid(restoreRq("unknown@example.com"), "http://rp/");

    assertEquals(EMAIL_HAS_BEEN_SENT, rs.getResultMessage());
    verifyNoInteractions(restorePasswordBidRepository, emailServiceFactory);
  }

  @ParameterizedTest
  @EnumSource(value = UserType.class, names = "INTERNAL", mode = EnumSource.Mode.EXCLUDE)
  void restorePasswordForNonInternalUserShouldReturnGenericMessage(UserType type) {
    var user = new User();
    user.setEmail("external@example.com");
    user.setUserType(type);
    when(userRepository.findByEmail("external@example.com")).thenReturn(Optional.of(user));

    var rs = handler.createRestorePasswordBid(restoreRq("external@example.com"), "http://rp/");

    assertEquals(EMAIL_HAS_BEEN_SENT, rs.getResultMessage());
    verifyNoInteractions(restorePasswordBidRepository, emailServiceFactory);
  }

  @Test
  void restorePasswordForInternalUserShouldCreateBidAndSendEmail() {
    var user = new User();
    user.setEmail("internal@example.com");
    user.setUserType(UserType.INTERNAL);
    when(userRepository.findByEmail("internal@example.com")).thenReturn(Optional.of(user));
    runEmailTasksInline();
    when(emailServiceFactory.getDefaultEmailService(true)).thenReturn(emailService);

    var rs = handler.createRestorePasswordBid(restoreRq("internal@example.com"), "http://rp/");

    assertEquals(EMAIL_HAS_BEEN_SENT, rs.getResultMessage());
    verify(restorePasswordBidRepository).deleteByEmail("internal@example.com");
    verify(restorePasswordBidRepository).save(any(RestorePasswordBid.class));
    verify(emailService).sendRestorePasswordEmail(eq("Password recovery"),
        eq(new String[]{"internal@example.com"}), any(), any());
  }

  @Test
  void restorePasswordWithUntrustedBaseUrlShouldNotSendEmail() {
    var user = new User();
    user.setEmail("internal@example.com");
    user.setUserType(UserType.INTERNAL);
    when(userRepository.findByEmail("internal@example.com")).thenReturn(Optional.of(user));

    var rs = handler.createRestorePasswordBid(restoreRq("internal@example.com"), null);

    assertEquals(EMAIL_HAS_BEEN_SENT, rs.getResultMessage());
    verifyNoInteractions(restorePasswordBidRepository, emailServiceFactory);
  }

  @Test
  void restorePasswordWithinCooldownShouldNotCreateBidOrSendEmail() {
    var user = new User();
    user.setEmail("internal@example.com");
    user.setUserType(UserType.INTERNAL);
    when(userRepository.findByEmail("internal@example.com")).thenReturn(Optional.of(user));
    var existingBid = new RestorePasswordBid();
    existingBid.setLastModifiedDate(Instant.now().minusSeconds(10));
    when(restorePasswordBidRepository.findByEmail("internal@example.com")).thenReturn(Optional.of(existingBid));

    var rs = handler.createRestorePasswordBid(restoreRq("internal@example.com"), "http://rp/");

    assertEquals(EMAIL_HAS_BEEN_SENT, rs.getResultMessage());
    verify(restorePasswordBidRepository, never()).deleteByEmail(any());
    verify(restorePasswordBidRepository, never()).save(any());
    verifyNoInteractions(emailServiceFactory);
  }

  @Test
  void restorePasswordAfterCooldownShouldReplaceBidAndSendEmail() {
    var user = new User();
    user.setEmail("internal@example.com");
    user.setUserType(UserType.INTERNAL);
    when(userRepository.findByEmail("internal@example.com")).thenReturn(Optional.of(user));
    var existingBid = new RestorePasswordBid();
    existingBid.setLastModifiedDate(Instant.now().minusSeconds(120));
    when(restorePasswordBidRepository.findByEmail("internal@example.com")).thenReturn(Optional.of(existingBid));
    runEmailTasksInline();
    when(emailServiceFactory.getDefaultEmailService(true)).thenReturn(emailService);

    handler.createRestorePasswordBid(restoreRq("internal@example.com"), "http://rp/");

    verify(restorePasswordBidRepository).deleteByEmail("internal@example.com");
    verify(restorePasswordBidRepository).save(any(RestorePasswordBid.class));
  }

  @Test
  void restorePasswordForInternalUserShouldNotSendEmailInRequestThread() {
    var user = new User();
    user.setEmail("internal@example.com");
    user.setUserType(UserType.INTERNAL);
    when(userRepository.findByEmail("internal@example.com")).thenReturn(Optional.of(user));

    var rs = handler.createRestorePasswordBid(restoreRq("internal@example.com"), "http://rp/");

    assertEquals(EMAIL_HAS_BEEN_SENT, rs.getResultMessage());
    verify(emailExecutorService).execute(any(Runnable.class));
    verifyNoInteractions(emailServiceFactory);
  }

  @Test
  void restorePasswordWhenMailServerNotConfiguredShouldStillReturnGenericMessage() {
    var user = new User();
    user.setEmail("internal@example.com");
    user.setUserType(UserType.INTERNAL);
    when(userRepository.findByEmail("internal@example.com")).thenReturn(Optional.of(user));
    runEmailTasksInline();
    when(emailServiceFactory.getDefaultEmailService(true))
        .thenThrow(new ReportPortalException(ErrorType.EMAIL_CONFIGURATION_IS_INCORRECT, "not configured"));

    var rs = handler.createRestorePasswordBid(restoreRq("internal@example.com"), "http://rp/");

    assertEquals(EMAIL_HAS_BEEN_SENT, rs.getResultMessage());
    verify(restorePasswordBidRepository).save(any(RestorePasswordBid.class));
  }

  @Test
  void restorePasswordWhenEmailQueueIsFullShouldStillReturnGenericMessage() {
    var user = new User();
    user.setEmail("internal@example.com");
    user.setUserType(UserType.INTERNAL);
    when(userRepository.findByEmail("internal@example.com")).thenReturn(Optional.of(user));
    doThrow(new TaskRejectedException("queue full")).when(emailExecutorService).execute(any(Runnable.class));

    var rs = handler.createRestorePasswordBid(restoreRq("internal@example.com"), "http://rp/");

    assertEquals(EMAIL_HAS_BEEN_SENT, rs.getResultMessage());
  }

  private void runEmailTasksInline() {
    doAnswer(inv -> {
      ((Runnable) inv.getArgument(0)).run();
      return null;
    }).when(emailExecutorService).execute(any(Runnable.class));
  }

  private static RestorePasswordRQ restoreRq(String email) {
    var rq = new RestorePasswordRQ();
    rq.setEmail(email);
    return rq;
  }

}
