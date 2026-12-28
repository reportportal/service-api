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

package com.epam.reportportal.base.demodata.world;

import com.epam.reportportal.base.core.item.UpdateTestItemHandler;
import com.epam.reportportal.base.demodata.world.DemoWorldLaunchWriter.WrittenLaunch;
import com.epam.reportportal.base.demodata.world.DemoWorldSettingsWriter.AppliedSettings;
import com.epam.reportportal.base.demodata.world.model.DemoIssue;
import com.epam.reportportal.base.demodata.world.model.DemoItem;
import com.epam.reportportal.base.demodata.world.model.DemoLaunchFile;
import com.epam.reportportal.base.demodata.world.model.DemoTicket;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.TestItemIssueGroup;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.issue.DefineIssueRQ;
import com.epam.reportportal.base.model.issue.IssueDefinition;
import com.epam.reportportal.base.reporting.Issue;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes the defect decisions of a written launch once, through {@link UpdateTestItemHandler#defineTestItemsIssues}:
 * defect type (built-in locator or the project's locator of {@code subtype:<long name>}), comment and ticket links,
 * with {@code autoAnalyzed=false}. Like the kit's import, decisions are written for failed items with statistics that
 * are the latest try; skipped items already got {@code NOT_ISSUE} on finish, and a failed item without an issue stays
 * To Investigate.
 */
@Service
@RequiredArgsConstructor
public class DemoWorldDecisionWriter {

  private final UpdateTestItemHandler updateTestItemHandler;
  private final TestItemRepository testItemRepository;

  /**
   * @param file       the launch file
   * @param written    the written launch
   * @param settings   the applied pack settings, for sub-type locators
   * @param tickets    ticket key to the ticket of the registry
   * @param caseIds    case key to the text that replaces its {@code ${case:KEY}} placeholder
   * @param user       the user the decisions are made by
   * @param membership the target project
   * @return the number of decisions written
   */
  @Transactional
  public int write(DemoLaunchFile file, WrittenLaunch written, AppliedSettings settings,
      Map<String, DemoTicket> tickets, UnaryOperator<String> caseIds, ReportPortalUser user,
      MembershipDetails membership) {
    Set<String> earlierTries = file.items().stream().map(DemoItem::retryOf).filter(Objects::nonNull)
        .collect(Collectors.toSet());
    List<IssueDefinition> definitions = new ArrayList<>();
    for (DemoItem item : file.items()) {
      DemoIssue issue = item.issue();
      if (issue == null || !"failed".equalsIgnoreCase(item.status()) || !item.hasStats()
          || earlierTries.contains(item.ref())
          || TestItemIssueGroup.NOT_ISSUE_FLAG.getValue().equalsIgnoreCase(issue.type())) {
        continue;
      }
      String uuid = written.itemUuids().get(item.ref());
      IssueDefinition definition = new IssueDefinition();
      definition.setId(testItemRepository.findByUuid(uuid)
          .orElseThrow(() -> new ReportPortalException(ErrorType.TEST_ITEM_NOT_FOUND, uuid)).getItemId());
      definition.setIssue(issue(issue, settings, tickets, caseIds));
      definitions.add(definition);
    }
    if (!definitions.isEmpty()) {
      DefineIssueRQ rq = new DefineIssueRQ();
      rq.setIssues(definitions);
      updateTestItemHandler.defineTestItemsIssues(membership, rq, user);
    }
    return definitions.size();
  }

  private static Issue issue(DemoIssue demo, AppliedSettings settings, Map<String, DemoTicket> tickets,
      UnaryOperator<String> caseIds) {
    Issue issue = new Issue();
    issue.setIssueType(settings.locator(demo.type()));
    issue.setComment(DemoCasePlaceholders.replace(demo.comment(), caseIds));
    issue.setAutoAnalyzed(false);
    issue.setIgnoreAnalyzer(false);
    if (demo.tickets() != null && !demo.tickets().isEmpty()) {
      Set<Issue.ExternalSystemIssue> links = new LinkedHashSet<>();
      for (String key : demo.tickets()) {
        DemoTicket ticket = tickets.get(key);
        if (ticket == null) {
          throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR, "Unknown demo ticket " + key);
        }
        links.add(link(ticket));
      }
      issue.setExternalSystemIssues(links);
    }
    return issue;
  }

  /**
   * The tracker fields come from the registry when it has them. Older exports do not; then the tracker URL is the
   * scheme and host of the ticket URL and the tracker project is the key without its number ({@code BUG-302} ->
   * {@code BUG}). The fallback goes away once every export carries the fields.
   */
  static Issue.ExternalSystemIssue link(DemoTicket ticket) {
    Issue.ExternalSystemIssue link = new Issue.ExternalSystemIssue();
    link.setTicketId(ticket.key());
    link.setUrl(ticket.url());
    if (ticket.btsUrl() != null) {
      link.setBtsUrl(ticket.btsUrl());
    } else {
      URI uri = URI.create(ticket.url());
      link.setBtsUrl(uri.getScheme() + "://" + uri.getAuthority());
    }
    if (ticket.btsProject() != null) {
      link.setBtsProject(ticket.btsProject());
    } else {
      int dash = ticket.key().lastIndexOf('-');
      link.setBtsProject(dash > 0 ? ticket.key().substring(0, dash) : ticket.key());
    }
    return link;
  }
}
