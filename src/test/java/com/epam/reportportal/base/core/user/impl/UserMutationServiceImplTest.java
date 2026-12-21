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

package com.epam.reportportal.base.core.user.impl;

import static com.epam.reportportal.base.ReportPortalUserUtil.getRpUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.auth.userdetails.UserAuthDataCacheEvictor;
import com.epam.reportportal.base.core.auth.TokenBlacklistService;
import com.epam.reportportal.base.core.events.domain.ChangeUserTypeEvent;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserType;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.Collections;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class UserMutationServiceImplTest {

  @Mock
  private UserRepository userRepository;

  @Mock
  private ProjectRepository projectRepository;

  @Mock
  private ApplicationEventPublisher eventPublisher;

  @Mock
  private TokenBlacklistService tokenBlacklistService;

  @Mock
  private PasswordEncoder passwordEncoder;

  @Mock
  private UserAuthDataCacheEvictor userAuthDataCacheEvictor;

  @InjectMocks
  private UserMutationServiceImpl userMutationService;

  private User user;
  private ReportPortalUser adminEditor;

  @BeforeEach
  void setUp() {
    adminEditor = getRpUser("admin", UserRole.ADMINISTRATOR, OrganizationRole.MANAGER, ProjectRole.EDITOR, 2L);
    user = new User();
    user.setId(1L);
    user.setLogin("user@example.com");
    user.setEmail("user@example.com");
    user.setFullName("Test User");
    user.setRole(UserRole.USER);
    user.setActive(true);
    user.setUserType(UserType.INTERNAL);
    user.setExternalId("ext-123");
  }

  @Nested
  @DisplayName("updateEmail")
  class UpdateEmail {

    @Test
    @DisplayName("Should allow admin to change external user email")
    void updateEmailWhenAdminAndExternalUserShouldUpdate() {
      user.setUserType(UserType.LDAP);
      user.setEmail("ldap@example.com");
      user.setLogin("ldap@example.com");
      when(userRepository.findIdByLoginForUpdate("ldap@example.com")).thenReturn(Optional.of(1L));
      when(userRepository.findByEmail("new@example.com")).thenReturn(Optional.empty());
      when(projectRepository.findUserProjects("ldap@example.com")).thenReturn(
          Collections.emptyList());

      userMutationService.updateEmail(user, "new@example.com", adminEditor);

      assertThat(user.getEmail()).isEqualTo("new@example.com");
    }

    @Test
    @DisplayName("Should reject blank email")
    void updateEmailWhenBlankShouldThrow() {
      assertThatThrownBy(
          () -> userMutationService.updateEmail(user, "  ", adminEditor))
          .isInstanceOf(ReportPortalException.class);
    }

    @Test
    @DisplayName("Should reject null email")
    void updateEmailWhenNullShouldThrow() {
      assertThatThrownBy(
          () -> userMutationService.updateEmail(user, null, adminEditor))
          .isInstanceOf(ReportPortalException.class);
    }

    @Test
    @DisplayName("Should reject invalid email format")
    void updateEmailWhenInvalidFormatShouldThrow() {
      assertThatThrownBy(
          () -> userMutationService.updateEmail(user, "not-an-email", adminEditor))
          .isInstanceOf(ReportPortalException.class);
    }

    @Test
    @DisplayName("Should reject duplicate email")
    void updateEmailWhenDuplicateShouldThrow() {
      when(userRepository.findIdByLoginForUpdate("user@example.com")).thenReturn(Optional.of(1L));
      var existingUser = new User();
      existingUser.setId(99L);
      when(userRepository.findByEmail("new@example.com")).thenReturn(Optional.of(existingUser));

      assertThatThrownBy(
          () -> userMutationService.updateEmail(user, "new@example.com", adminEditor))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("already exists");
    }

    @Test
    @DisplayName("Should fail when a concurrent change already moved the login")
    void updateEmailWhenLoginChangedConcurrentlyShouldThrowUserNotFound() {
      when(userRepository.findIdByLoginForUpdate("user@example.com")).thenReturn(Optional.empty());

      assertThatThrownBy(() -> userMutationService.updateEmail(user, "new@example.com", adminEditor))
          .isInstanceOf(ReportPortalException.class)
          .extracting(e -> ((ReportPortalException) e).getErrorType())
          .isEqualTo(ErrorType.USER_NOT_FOUND);
      verify(userRepository, never()).replaceOwnerLogin(any(), any());
      verify(tokenBlacklistService, never()).revokeUserTokens(any());
      assertThat(user.getLogin()).isEqualTo("user@example.com");
    }

    @Test
    @DisplayName("Should lock the user row before moving the ownership")
    void updateEmailWhenValidShouldLockUserBeforeMovingOwnership() {
      when(userRepository.findIdByLoginForUpdate("user@example.com")).thenReturn(Optional.of(1L));
      when(userRepository.findByEmail("new@example.com")).thenReturn(Optional.empty());
      when(projectRepository.findUserProjects("user@example.com")).thenReturn(Collections.emptyList());

      userMutationService.updateEmail(user, "new@example.com", adminEditor);

      var order = inOrder(userRepository);
      order.verify(userRepository).findIdByLoginForUpdate("user@example.com");
      order.verify(userRepository).replaceOwnerLogin("user@example.com", "new@example.com");
    }

    @Test
    @DisplayName("Should skip update when email is same")
    void updateEmailWhenSameEmailShouldNoOp() {
      userMutationService.updateEmail(user, "user@example.com", adminEditor);

      verify(userRepository, never()).findByEmail(any());
      assertThat(user.getEmail()).isEqualTo("user@example.com");
    }

    @Test
    @DisplayName("Should update email and sync login")
    void updateEmailWhenValidShouldUpdateEmailAndLogin() {
      when(userRepository.findIdByLoginForUpdate("user@example.com")).thenReturn(Optional.of(1L));
      when(userRepository.findByEmail("new@example.com")).thenReturn(Optional.empty());
      when(projectRepository.findUserProjects("user@example.com")).thenReturn(
          Collections.emptyList());

      userMutationService.updateEmail(user, "new@example.com", adminEditor);

      assertThat(user.getEmail()).isEqualTo("new@example.com");
      assertThat(user.getLogin()).isEqualTo("new@example.com");
      verify(tokenBlacklistService).revokeUserTokens(user);
      verify(userRepository).replaceOwnerLogin("user@example.com", "new@example.com");
      verify(userAuthDataCacheEvictor).evictUser("ext-123", "user@example.com", "new@example.com");
    }

    @Test
    @DisplayName("Should let an administrator change their own email")
    void updateEmailWhenAdminSelfShouldUpdate() {
      when(userRepository.findIdByLoginForUpdate("user@example.com")).thenReturn(Optional.of(1L));
      var adminSelf = getRpUser("user@example.com", UserRole.ADMINISTRATOR, OrganizationRole.MANAGER,
          ProjectRole.EDITOR, 1L);
      when(userRepository.findByEmail("new@example.com")).thenReturn(Optional.empty());
      when(projectRepository.findUserProjects("user@example.com")).thenReturn(Collections.emptyList());

      userMutationService.updateEmail(user, "new@example.com", adminSelf);

      assertThat(user.getEmail()).isEqualTo("new@example.com");
      assertThat(user.getLogin()).isEqualTo("new@example.com");
    }

    @Test
    @DisplayName("Should reject a non-administrator changing their own email with ACCESS_DENIED")
    void updateEmailWhenUserSelfShouldThrowAccessDenied() {
      var self = getRpUser("user@example.com", UserRole.USER, OrganizationRole.MEMBER, ProjectRole.EDITOR,
          1L);

      assertThatThrownBy(() -> userMutationService.updateEmail(user, "new@example.com", self))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("Only an administrator can change the email")
          .extracting(e -> ((ReportPortalException) e).getErrorType())
          .isEqualTo(ErrorType.ACCESS_DENIED);

      assertThat(user.getEmail()).isEqualTo("user@example.com");
      assertThat(user.getLogin()).isEqualTo("user@example.com");
      verify(userRepository, never()).findByEmail(any());
      verify(tokenBlacklistService, never()).revokeUserTokens(any());
    }

    @Test
    @DisplayName("Should accept the unchanged email from a non-administrator as a no-op")
    void updateEmailWhenUserSendsSameEmailShouldNoOp() {
      var self = getRpUser("user@example.com", UserRole.USER, OrganizationRole.MEMBER, ProjectRole.EDITOR,
          1L);

      userMutationService.updateEmail(user, "User@Example.com", self);

      assertThat(user.getEmail()).isEqualTo("user@example.com");
      verify(tokenBlacklistService, never()).revokeUserTokens(any());
    }
  }

  @Nested
  @DisplayName("updateFullName")
  class UpdateFullName {

    @Test
    @DisplayName("Should allow admin to change external user full name")
    void updateFullNameWhenAdminAndExternalUserShouldUpdate() {
      user.setUserType(UserType.GITHUB);

      userMutationService.updateFullName(user, "New Name", adminEditor);

      assertThat(user.getFullName()).isEqualTo("New Name");
    }

    @Test
    @DisplayName("Should reject blank full name")
    void updateFullNameWhenBlankShouldThrow() {
      assertThatThrownBy(
          () -> userMutationService.updateFullName(user, "  ", adminEditor))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("must not be empty");
    }

    @Test
    @DisplayName("Should reject full name shorter than 3 characters")
    void updateFullNameWhenTooShortShouldThrow() {
      assertThatThrownBy(
          () -> userMutationService.updateFullName(user, "Ab", adminEditor))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("length must be between");
    }

    @Test
    @DisplayName("Should reject full name longer than 60 characters")
    void updateFullNameWhenTooLongShouldThrow() {
      var longName = "A".repeat(61);
      assertThatThrownBy(
          () -> userMutationService.updateFullName(user, longName, adminEditor))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("length must be between");
    }

    @Test
    @DisplayName("Should reject full name with invalid characters")
    void updateFullNameWhenInvalidCharsShouldThrow() {
      assertThatThrownBy(
          () -> userMutationService.updateFullName(user, "Name<script>", adminEditor))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("may only contain");
    }

    @Test
    @DisplayName("Should accept valid full name")
    void updateFullNameWhenValidShouldUpdate() {
      userMutationService.updateFullName(user, "John O'Brien-Smith", adminEditor);

      assertThat(user.getFullName()).isEqualTo("John O'Brien-Smith");
    }
  }

  @Nested
  @DisplayName("updateInstanceRole")
  class UpdateInstanceRole {

    @Test
    @DisplayName("Should reject blank role")
    void updateInstanceRoleWhenBlankShouldThrow() {
      assertThatThrownBy(
          () -> userMutationService.updateInstanceRole(user, "  ", adminEditor))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("must not be empty");
    }

    @Test
    @DisplayName("Should reject null role")
    void updateInstanceRoleWhenNullShouldThrow() {
      assertThatThrownBy(
          () -> userMutationService.updateInstanceRole(user, null, adminEditor))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("must not be empty");
    }

    @Test
    @DisplayName("Should reject invalid role value")
    void updateInstanceRoleWhenInvalidShouldThrow() {
      assertThatThrownBy(
          () -> userMutationService.updateInstanceRole(user, "SUPER_USER", adminEditor))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("Incorrect specified Account Role");
    }

    @Test
    @DisplayName("Should update role when role changes")
    void updateInstanceRoleWhenRoleChangesShouldUpdateRole() {
      // When
      userMutationService.updateInstanceRole(user, "ADMINISTRATOR", adminEditor);

      // Then
      assertThat(user.getRole()).isEqualTo(UserRole.ADMINISTRATOR);
    }

    @Test
    @DisplayName("Should publish change event when role changes")
    void updateInstanceRoleWhenRoleChangesShouldPublishChangeUserTypeEvent() {
      // When
      userMutationService.updateInstanceRole(user, "ADMINISTRATOR", adminEditor);

      // Then
      verify(eventPublisher).publishEvent(any(ChangeUserTypeEvent.class));
    }

    @Test
    @DisplayName("Should revoke user tokens when role changes")
    void updateInstanceRoleWhenRoleChangesShouldRevokeUserTokens() {
      // When
      userMutationService.updateInstanceRole(user, "ADMINISTRATOR", adminEditor);

      // Then
      verify(tokenBlacklistService).revokeUserTokens(user);
    }

    @Test
    @DisplayName("Should not change role when requested role is the same")
    void updateInstanceRoleWhenRoleUnchangedShouldKeepRole() {
      // When
      userMutationService.updateInstanceRole(user, "USER", adminEditor);

      // Then
      assertThat(user.getRole()).isEqualTo(UserRole.USER);
    }

    @Test
    @DisplayName("Should not publish event when role is unchanged")
    void updateInstanceRoleWhenRoleUnchangedShouldNotPublishEvent() {
      // When
      userMutationService.updateInstanceRole(user, "USER", adminEditor);

      // Then
      verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    @DisplayName("Should not revoke tokens when role is unchanged")
    void updateInstanceRoleWhenRoleUnchangedShouldNotRevokeTokens() {
      // When
      userMutationService.updateInstanceRole(user, "USER", adminEditor);

      // Then
      verify(tokenBlacklistService, never()).revokeUserTokens(any());
    }
  }

  @Nested
  @DisplayName("updatePassword")
  class UpdatePassword {

    @Test
    @DisplayName("Should encode password and revoke user tokens")
    void updatePasswordWhenValidShouldEncodeAndRevokeTokens() {
      when(passwordEncoder.encode("newPassword")).thenReturn("encoded-password");

      userMutationService.updatePassword(user, "newPassword");

      assertThat(user.getPassword()).isEqualTo("encoded-password");
      verify(tokenBlacklistService).revokeUserTokens(user);
    }
  }

  @Nested
  @DisplayName("updateActive")
  class UpdateActive {

    @Test
    @DisplayName("Should reject null value")
    void updateActiveWhenNullShouldThrow() {
      assertThatThrownBy(() -> userMutationService.updateActive(user, null))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("must not be null");
    }

    @Test
    @DisplayName("Should reject non-boolean value")
    void updateActiveWhenNonBooleanShouldThrow() {
      assertThatThrownBy(() -> userMutationService.updateActive(user, "yes"))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("must be a boolean");
    }

    @Test
    @DisplayName("Should accept valid boolean")
    void updateActiveWhenValidShouldUpdate() {
      userMutationService.updateActive(user, false);

      assertThat(user.getActive()).isFalse();
    }

    @Test
    @DisplayName("Should revoke user tokens when account is disabled")
    void updateActiveWhenDisabledShouldRevokeUserTokens() {
      userMutationService.updateActive(user, false);

      verify(tokenBlacklistService).revokeUserTokens(user);
    }

    @Test
    @DisplayName("Should not revoke tokens when account is enabled")
    void updateActiveWhenEnabledShouldNotRevokeTokens() {
      user.setActive(false);

      userMutationService.updateActive(user, true);

      verify(tokenBlacklistService, never()).revokeUserTokens(any());
    }
  }

  @Nested
  @DisplayName("updateAccountType")
  class UpdateAccountType {

    @Test
    @DisplayName("Should reject blank account type")
    void updateAccountTypeWhenBlankShouldThrow() {
      assertThatThrownBy(() -> userMutationService.updateAccountType(user, "  ", true))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("must not be empty");
    }

    @Test
    @DisplayName("Should reject null account type")
    void updateAccountTypeWhenNullShouldThrow() {
      assertThatThrownBy(() -> userMutationService.updateAccountType(user, null, true))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("must not be empty");
    }

    @Test
    @DisplayName("Should reject UPSA account type when restricted")
    void updateAccountTypeWhenUpsaShouldThrow() {
      assertThatThrownBy(() -> userMutationService.updateAccountType(user, "UPSA", true))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("can only be set to INTERNAL or SCIM");
    }

    @Test
    @DisplayName("Should reject LDAP account type when restricted")
    void updateAccountTypeWhenLdapShouldThrow() {
      assertThatThrownBy(() -> userMutationService.updateAccountType(user, "LDAP", true))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("can only be set to INTERNAL or SCIM");
    }

    @Test
    @DisplayName("Should reject SAML account type when restricted")
    void updateAccountTypeWhenSamlShouldThrow() {
      assertThatThrownBy(() -> userMutationService.updateAccountType(user, "SAML", true))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("can only be set to INTERNAL or SCIM");
    }

    @Test
    @DisplayName("Should reject GITHUB account type when restricted")
    void updateAccountTypeWhenGithubShouldThrow() {
      assertThatThrownBy(() -> userMutationService.updateAccountType(user, "GITHUB", true))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("can only be set to INTERNAL or SCIM");
    }

    @Test
    @DisplayName("Should reject invalid account type")
    void updateAccountTypeWhenInvalidShouldThrow() {
      assertThatThrownBy(() -> userMutationService.updateAccountType(user, "UNKNOWN", true))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("Incorrect specified Account Type");
    }

    @Test
    @DisplayName("Should accept INTERNAL account type")
    void updateAccountTypeWhenInternalShouldUpdate() {
      userMutationService.updateAccountType(user, "INTERNAL", true);

      assertThat(user.getUserType()).isEqualTo(UserType.INTERNAL);
    }

    @Test
    @DisplayName("Should accept SCIM account type")
    void updateAccountTypeWhenScimShouldUpdate() {
      userMutationService.updateAccountType(user, "SCIM", true);

      assertThat(user.getUserType()).isEqualTo(UserType.SCIM);
    }

    @Test
    @DisplayName("Should accept GITHUB account type when unrestricted")
    void updateAccountTypeWhenGithubAndUnrestrictedShouldUpdate() {
      userMutationService.updateAccountType(user, "GITHUB", false);

      assertThat(user.getUserType()).isEqualTo(UserType.GITHUB);
    }
  }

  @Nested
  @DisplayName("updateExternalId")
  class UpdateExternalId {

    @Test
    @DisplayName("Should reject blank external ID")
    void updateExternalIdWhenBlankShouldThrow() {
      assertThatThrownBy(() -> userMutationService.updateExternalId(user, "  "))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("must not be empty");
    }

    @Test
    @DisplayName("Should reject duplicate external ID")
    void updateExternalIdWhenDuplicateShouldThrow() {
      var existingUser = new User();
      existingUser.setId(99L);
      when(userRepository.findByExternalId("dup-ext")).thenReturn(Optional.of(existingUser));

      assertThatThrownBy(() -> userMutationService.updateExternalId(user, "dup-ext"))
          .isInstanceOf(ReportPortalException.class)
          .hasMessageContaining("already exists");
    }

    @Test
    @DisplayName("Should allow setting same external ID on same user")
    void updateExternalIdWhenSameUserShouldSucceed() {
      when(userRepository.findByExternalId("ext-123")).thenReturn(Optional.of(user));

      userMutationService.updateExternalId(user, "ext-123");

      assertThat(user.getExternalId()).isEqualTo("ext-123");
    }

    @Test
    @DisplayName("Should accept valid external ID")
    void updateExternalIdWhenValidShouldUpdate() {
      when(userRepository.findByExternalId("new-ext")).thenReturn(Optional.empty());

      userMutationService.updateExternalId(user, "new-ext");

      assertThat(user.getExternalId()).isEqualTo("new-ext");
    }
  }
}
