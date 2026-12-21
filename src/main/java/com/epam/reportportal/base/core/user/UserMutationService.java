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

package com.epam.reportportal.base.core.user;

import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;

/**
 * Service for mutating user entity attributes with validation and authorization checks.
 */
public interface UserMutationService {

  /**
   * Updates user email (and login) with validation and duplicate checking. Only an instance administrator may change an
   * email, their own included; anyone else gets ACCESS_DENIED. Email equals login, so the change revokes the JWTs
   * previously issued to the user (their old login and external id as subject) and their Grafana sessions, and moves
   * the ownership of dashboards, widgets and filters to the new login. API keys are not revoked: they are bound to the
   * user id and stay valid. A concurrent change of the same user's email that committed first makes this one fail
   * with USER_NOT_FOUND. Sending the current email unchanged is a no-op for everyone.
   *
   * @param user     the user entity to update
   * @param rawEmail the new email address (will be normalized)
   * @param editor   the user performing the update (used for authorization)
   */
  void updateEmail(User user, String rawEmail, ReportPortalUser editor);

  /**
   * Updates user full name with format and length validation.
   *
   * @param user     the user entity to update
   * @param fullName the new full name
   * @param editor   the user performing the update (used for authorization)
   */
  void updateFullName(User user, String fullName, ReportPortalUser editor);

  /**
   * Updates user instance-level role (ADMINISTRATOR or USER).
   *
   * @param user   the user entity to update
   * @param role   the new role as string
   * @param editor the user performing the update (used for audit event)
   */
  void updateInstanceRole(User user, String role, ReportPortalUser editor);

  /**
   * Updates the user's password and revokes all previously issued tokens for the user.
   *
   * @param user        the user entity to update
   * @param rawPassword the new plain-text password (will be encoded)
   */
  void updatePassword(User user, String rawPassword);

  /**
   * Updates user active status.
   *
   * @param user  the user entity to update
   * @param value the active status as boolean
   */
  void updateActive(User user, Object value);

  /**
   * Updates user account type.
   *
   * @param user                 the user entity to update
   * @param accountType          the new account type as string
   * @param restrictAllowedTypes when {@code true}, only INTERNAL or SCIM are allowed
   */
  void updateAccountType(User user, String accountType, boolean restrictAllowedTypes);

  /**
   * Updates user external ID with duplicate checking.
   *
   * @param user       the user entity to update
   * @param externalId the new external ID
   */
  void updateExternalId(User user, String externalId);

  /**
   * Normalizes and validates email format.
   *
   * @param rawEmail the email to normalize
   * @return normalized email
   */
  String normalizeAndValidateEmail(String rawEmail);

  /**
   * Checks if email is unique across all users.
   *
   * @param email the email to check
   */
  void checkEmailUniqueness(String email);
}
