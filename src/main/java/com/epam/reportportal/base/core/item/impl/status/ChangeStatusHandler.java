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

package com.epam.reportportal.base.core.item.impl.status;

import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.ReportingItemQueries.ItemState;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import javax.annotation.Nullable;

/**
 * Drives parent status recalculation for finished children.
 *
 * @author <a href="mailto:ivan_budayeu@epam.com">Ivan Budayeu</a>
 */
public interface ChangeStatusHandler {

  void changeParentStatus(TestItem childItem, MembershipDetails membershipDetails, ReportPortalUser user);

  /**
   * {@link #changeParentStatus(TestItem, MembershipDetails, ReportPortalUser)} for the finish of one item that has
   * no children, where the parent is almost always still in progress and nothing has to change. The state of the
   * parent is first read with one statement, without loading the entity; the parent is loaded and updated as usual
   * only when that state says a change is possible.
   * <p>
   * That read does not see unflushed changes. The caller must guarantee that the persistence context holds no
   * unflushed change of the parent, of its results or of its issue, and that the launch advisory lock is held. Do
   * not call it from a loop that finishes several items of one parent before flushing.
   *
   * @param childItem         the finished item
   * @param membershipDetails project and organization of the request
   * @param user              the user for the published activities
   */
  void changeParentStatusOfFinishedLeaf(TestItem childItem, MembershipDetails membershipDetails,
      ReportPortalUser user);

  /**
   * The same for a caller that has already read the state of the parent, under the lock of the launch and before
   * anything in its transaction touched the parent, so that it is not read twice.
   *
   * @param childItem         the finished item
   * @param parent            committed state of the parent, {@code null} if the parent was not found
   * @param membershipDetails project and organization of the request
   * @param user              the user for the published activities
   */
  void changeParentStatusOfFinishedLeaf(TestItem childItem, @Nullable ItemState parent,
      MembershipDetails membershipDetails, ReportPortalUser user);

  void changeLaunchStatus(Launch launch);
}
