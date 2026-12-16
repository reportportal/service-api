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

package com.epam.reportportal.extension.event;

import com.epam.reportportal.base.core.events.domain.AbstractEvent;
import com.epam.reportportal.base.reporting.Issue;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Published to plugins when a user links external tickets to a test item or unlinks them: through the link and unlink
 * endpoints, or by changing the tickets while defining the item's issue. It is delivered after the change is
 * committed, on a background thread, and an exception thrown by a listener does not affect the change.
 *
 * <p>Tickets linked by the auto-analyzer or reported by an agent do not raise this event.
 */
@Getter
@NoArgsConstructor
public class TestItemTicketsChangedEvent extends AbstractEvent<Void> {

  private Long launchId;
  private Long itemId;
  private String itemUuid;
  private List<Issue.ExternalSystemIssue> linkedTickets = List.of();
  private List<Issue.ExternalSystemIssue> unlinkedTickets = List.of();

  /**
   * @param userId          ID of the user who changed the tickets
   * @param userLogin       Login of the user who changed the tickets
   * @param organizationId  Organization ID
   * @param projectId       Project ID
   * @param launchId        Launch ID of the test item
   * @param itemId          Test item ID
   * @param itemUuid        Test item UUID
   * @param linkedTickets   Tickets the item was not linked to before
   * @param unlinkedTickets Tickets the item is no longer linked to
   */
  public TestItemTicketsChangedEvent(Long userId, String userLogin, Long organizationId, Long projectId,
      Long launchId, Long itemId, String itemUuid, List<Issue.ExternalSystemIssue> linkedTickets,
      List<Issue.ExternalSystemIssue> unlinkedTickets) {
    super(userId, userLogin);
    this.organizationId = organizationId;
    this.projectId = projectId;
    this.launchId = launchId;
    this.itemId = itemId;
    this.itemUuid = itemUuid;
    this.linkedTickets = List.copyOf(linkedTickets);
    this.unlinkedTickets = List.copyOf(unlinkedTickets);
  }

  /**
   * Plugins receive this event inside the instance; it is not sent to the domain events exchange, where
   * {@code LinkTicketEvent} already carries the change.
   */
  @Override
  public boolean shouldPublishToRabbitMq() {
    return false;
  }
}
