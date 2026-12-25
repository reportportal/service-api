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

package com.epam.reportportal.base.infrastructure.persistence.dao;

import com.epam.reportportal.base.infrastructure.persistence.entity.bts.Ticket;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data repository for BTS issue ticket links.
 *
 * @author Pavel Bortnik
 */
public interface TicketRepository extends ReportPortalRepository<Ticket, Long>,
    TicketRepositoryCustom {

  Optional<Ticket> findByTicketId(String ticketId);

  List<Ticket> findByTicketIdIn(List<String> ticketId);

  Optional<Ticket> findByTicketIdAndBtsProject(String ticketId, String btsProject);

  /**
   * Finds a ticket by its identity: ticket id, bug tracker URL and bug tracker project. The
   * ticket table has no unique constraint, so the row with the lowest id wins when old duplicates
   * exist.
   *
   * @param ticketId   Ticket id in the bug tracker
   * @param btsUrl     Bug tracker URL
   * @param btsProject Bug tracker project
   * @return the matching ticket, if any
   */
  Optional<Ticket> findFirstByTicketIdAndBtsUrlAndBtsProjectOrderByIdAsc(String ticketId,
      String btsUrl, String btsProject);
}
