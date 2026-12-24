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

package com.epam.reportportal.base.core.user;

import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.model.DeleteBulkRS;
import com.epam.reportportal.base.reporting.OperationCompletionRS;
import java.util.List;

/**
 * Delete request handler
 *
 * @author Aliaksandr_Kazantsau
 */
public interface DeleteUserHandler {

  /**
   * Delete User, User Personal Project, User Photo. User Dashboard, Widgets, Filters still available.
   *
   * @param userId      User to be deleted
   * @param currentUser User performing the edit operation
   * @return Operation result
   */
  OperationCompletionRS deleteUser(Long userId, ReportPortalUser currentUser);

  /**
   * Deletes a user like {@link #deleteUser} but sends no deletion e-mail. For users that never signed in, such as
   * the people of the demo data.
   *
   * @param userId      User to be deleted
   * @param currentUser User performing the edit operation
   * @return Operation result
   */
  OperationCompletionRS deleteUserWithoutNotification(Long userId, ReportPortalUser currentUser);

  DeleteBulkRS deleteUsers(List<Long> ids, ReportPortalUser currentUser);

}
