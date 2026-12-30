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

package com.epam.reportportal.base.core.item.impl;

import static java.util.Optional.ofNullable;

import com.epam.reportportal.base.core.item.ExternalTicketHandler;
import com.epam.reportportal.base.infrastructure.persistence.dao.TicketRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.bts.Ticket;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueEntity;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.model.item.UnlinkExternalIssueRQ;
import com.epam.reportportal.base.reporting.Issue;
import com.epam.reportportal.base.util.DbText;
import com.epam.reportportal.base.ws.converter.converters.TicketConverter;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.apache.commons.collections.CollectionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Links external BTS issues to test items in bulk.
 *
 * @author <a href="mailto:pavel_bortnik@epam.com">Pavel Bortnik</a>
 */
@Component
public class ExternalTicketHandlerImpl implements ExternalTicketHandler {

  @Autowired
  private TicketRepository ticketRepository;

  @Override
  public void linkExternalTickets(String submitter, List<IssueEntity> issueEntities,
      List<Issue.ExternalSystemIssue> tickets) {
    Set<Ticket> ticketsToLink = resolveTickets(tickets, submitter, false);
    List<Ticket> savedTickets = ticketRepository.saveAll(ticketsToLink);
    issueEntities.forEach(entity -> {
      entity.getTickets().addAll(savedTickets);
      entity.setAutoAnalyzed(false);
    });
  }

  @Override
  public void unlinkExternalTickets(List<TestItem> items, UnlinkExternalIssueRQ request) {
    items.forEach(testItem -> {
      IssueEntity issue = testItem.getItemResults().getIssue();
      if (issue.getTickets().removeIf(it -> request.getTicketIds().contains(it.getTicketId()))) {
        issue.setAutoAnalyzed(false);
      }
    });
  }

  @Override
  public void updateLinking(String submitter, IssueEntity issueEntity,
      Set<Issue.ExternalSystemIssue> externalTickets) {
    ofNullable(externalTickets).ifPresent(tickets -> {
      Set<Ticket> existedTickets = resolveTickets(tickets, submitter, true);
      issueEntity.getTickets().removeIf(it -> !existedTickets.contains(it));
      issueEntity.getTickets().addAll(existedTickets);
      existedTickets.stream().filter(it -> CollectionUtils.isEmpty(it.getIssues()))
          .forEach(it -> it.getIssues().add(issueEntity));
    });
  }

  /**
   * Maps the requested tickets to ticket entities. A ticket is identified by its ticket id, bug
   * tracker URL and bug tracker project: a stored ticket is reused only when all three match,
   * otherwise a new ticket is created. The URL fields of a reused ticket are never changed, as the
   * ticket may be linked to other items.
   *
   * @param externalIssues   {@link com.epam.reportportal.base.reporting.Issue.ExternalSystemIssue}
   * @param username         {@link User#login}
   * @param resubmitExisting whether to set the submitter and submit date on reused tickets too
   * @return {@link Set} of the {@link Ticket}
   */
  private Set<Ticket> resolveTickets(Collection<Issue.ExternalSystemIssue> externalIssues,
      String username, boolean resubmitExisting) {
    if (CollectionUtils.isEmpty(externalIssues)) {
      return Collections.emptySet();
    }
    cleanTexts(externalIssues);
    Set<Ticket> tickets = new LinkedHashSet<>();
    externalIssues.forEach(it -> {
      Optional<Ticket> existing =
          ticketRepository.findFirstByTicketIdAndBtsUrlAndBtsProjectOrderByIdAsc(
              it.getTicketId(), it.getBtsUrl(), it.getBtsProject());
      Ticket ticket = existing.orElseGet(() -> TicketConverter.TO_TICKET.apply(it));
      if (existing.isEmpty() || resubmitExisting) {
        ticket.setSubmitter(username);
        ticket.setSubmitDate(ofNullable(it.getSubmitDate()).orElse(Instant.now()));
      }
      tickets.add(ticket);
    });
    return tickets;
  }

  /**
   * Prepares the tickets for the database before they are searched.
   */
  private static void cleanTexts(Collection<Issue.ExternalSystemIssue> tickets) {
    for (Issue.ExternalSystemIssue ticket : tickets) {
      ticket.setTicketId(DbText.clean(ticket.getTicketId()));
      ticket.setBtsProject(DbText.clean(ticket.getBtsProject()));
      ticket.setUrl(DbText.clean(ticket.getUrl()));
      ticket.setBtsUrl(DbText.clean(ticket.getBtsUrl()));
      ticket.setPluginName(DbText.clean(ticket.getPluginName()));
    }
  }

}
