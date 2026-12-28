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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.infrastructure.persistence.dao.TicketRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.bts.Ticket;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueEntity;
import com.epam.reportportal.base.reporting.Issue.ExternalSystemIssue;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@SuppressWarnings("unchecked")
class ExternalTicketHandlerImplTest {

  private static final String TICKET_ID = "ZZREPRO-1";
  private static final String PROJECT = "PROJ";
  private static final String ALPHA = "https://alpha.example.com";
  private static final String BETA = "https://beta.example.com";

  @Mock
  private TicketRepository ticketRepository;

  @InjectMocks
  private ExternalTicketHandlerImpl handler;

  @BeforeEach
  void setUp() {
    when(ticketRepository.saveAll(anyIterable())).thenAnswer(
        inv -> new ArrayList<>((Collection<Ticket>) inv.getArgument(0)));
    when(ticketRepository.findFirstByTicketIdAndBtsUrlAndBtsProjectOrderByIdAsc(any(), any(),
        any())).thenReturn(Optional.empty());
  }

  @Test
  void linkReusesStoredTicketWithSameIdUrlAndProject() {
    Ticket stored = storedTicket(1L, ALPHA, "old-submitter");
    when(ticketRepository.findFirstByTicketIdAndBtsUrlAndBtsProjectOrderByIdAsc(TICKET_ID, ALPHA,
        PROJECT)).thenReturn(Optional.of(stored));
    IssueEntity issue = issueEntity();

    handler.linkExternalTickets("user", List.of(issue), new ArrayList<>(List.of(request(ALPHA))));

    assertEquals(1, issue.getTickets().size());
    assertSame(stored, issue.getTickets().iterator().next());
    assertEquals("old-submitter", stored.getSubmitter());
    assertEquals(ALPHA + "/stored", stored.getUrl());
    assertFalse(issue.getAutoAnalyzed());
  }

  @Test
  void linkCreatesNewTicketWhenOnlyTicketIdMatches() {
    Ticket alpha = storedTicket(1L, ALPHA, "old-submitter");
    when(ticketRepository.findFirstByTicketIdAndBtsUrlAndBtsProjectOrderByIdAsc(TICKET_ID, ALPHA,
        PROJECT)).thenReturn(Optional.of(alpha));
    IssueEntity issue = issueEntity();

    handler.linkExternalTickets("user", List.of(issue), new ArrayList<>(List.of(request(BETA))));

    Ticket linked = issue.getTickets().iterator().next();
    assertNull(linked.getId());
    assertEquals(BETA, linked.getBtsUrl());
    assertEquals(BETA + "/browse/" + TICKET_ID, linked.getUrl());
    assertEquals("user", linked.getSubmitter());
    assertEquals(ALPHA, alpha.getBtsUrl());
    verify(ticketRepository).findFirstByTicketIdAndBtsUrlAndBtsProjectOrderByIdAsc(TICKET_ID, BETA,
        PROJECT);
  }

  @Test
  void linkSameTicketIdFromTwoTrackersInOneRequestKeepsBoth() {
    IssueEntity issue = issueEntity();

    handler.linkExternalTickets("user", List.of(issue),
        new ArrayList<>(List.of(request(ALPHA), request(BETA), request(ALPHA))));

    ArgumentCaptor<Iterable<Ticket>> saved = ArgumentCaptor.forClass(Iterable.class);
    verify(ticketRepository).saveAll(saved.capture());
    assertEquals(2, ((Collection<Ticket>) saved.getValue()).size());
    assertEquals(2, issue.getTickets().size());
  }

  @Test
  void updateLinkingDoesNotOverwriteUrlFieldsOfStoredTicket() {
    Ticket stored = storedTicket(1L, ALPHA, "old-submitter");
    when(ticketRepository.findFirstByTicketIdAndBtsUrlAndBtsProjectOrderByIdAsc(TICKET_ID, ALPHA,
        PROJECT)).thenReturn(Optional.of(stored));
    ExternalSystemIssue rq = request(ALPHA);
    rq.setUrl("https://changed.example.com/" + TICKET_ID);
    rq.setPluginName("other-plugin");
    IssueEntity issue = issueEntity();

    handler.updateLinking("user", issue, Set.of(rq));

    assertSame(stored, issue.getTickets().iterator().next());
    assertEquals(ALPHA, stored.getBtsUrl());
    assertEquals(PROJECT, stored.getBtsProject());
    assertEquals(ALPHA + "/stored", stored.getUrl());
    assertEquals("JIRA", stored.getPluginName());
    assertEquals("user", stored.getSubmitter());
  }

  @Test
  void updateLinkingReplacesTicketFromAnotherTracker() {
    Ticket alpha = storedTicket(1L, ALPHA, "old-submitter");
    IssueEntity issue = issueEntity();
    issue.getTickets().add(alpha);

    handler.updateLinking("user", issue, Set.of(request(BETA)));

    assertEquals(1, issue.getTickets().size());
    Ticket linked = issue.getTickets().iterator().next();
    assertEquals(BETA, linked.getBtsUrl());
    assertNull(linked.getId());
    assertEquals(ALPHA, alpha.getBtsUrl());
    assertEquals(ALPHA + "/stored", alpha.getUrl());
  }

  @Test
  void updateLinkingWithNullTicketsKeepsLinks() {
    Ticket alpha = storedTicket(1L, ALPHA, "old-submitter");
    IssueEntity issue = issueEntity();
    issue.getTickets().add(alpha);

    handler.updateLinking("user", issue, null);

    assertEquals(Set.of(alpha), issue.getTickets());
  }

  private static ExternalSystemIssue request(String btsUrl) {
    ExternalSystemIssue issue = new ExternalSystemIssue();
    issue.setTicketId(TICKET_ID);
    issue.setBtsUrl(btsUrl);
    issue.setBtsProject(PROJECT);
    issue.setUrl(btsUrl + "/browse/" + TICKET_ID);
    issue.setPluginName("JIRA");
    return issue;
  }

  private static Ticket storedTicket(Long id, String btsUrl, String submitter) {
    Ticket ticket = new Ticket();
    ticket.setId(id);
    ticket.setTicketId(TICKET_ID);
    ticket.setBtsUrl(btsUrl);
    ticket.setBtsProject(PROJECT);
    ticket.setUrl(btsUrl + "/stored");
    ticket.setPluginName("JIRA");
    ticket.setSubmitter(submitter);
    ticket.setSubmitDate(Instant.EPOCH);
    return ticket;
  }

  private static IssueEntity issueEntity() {
    IssueEntity issue = new IssueEntity();
    issue.setAutoAnalyzed(true);
    return issue;
  }
}
