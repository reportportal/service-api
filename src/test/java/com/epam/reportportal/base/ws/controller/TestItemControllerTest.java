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

package com.epam.reportportal.base.ws.controller;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.core.analyzer.auto.client.model.SuggestInfo;
import com.epam.reportportal.base.core.events.domain.item.TestItemStatusChangedEvent;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.TestItemIssueGroup;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.issue.DefineIssueRQ;
import com.epam.reportportal.base.model.issue.IssueDefinition;
import com.epam.reportportal.base.model.item.LinkExternalIssueRQ;
import com.epam.reportportal.base.model.item.UnlinkExternalIssueRQ;
import com.epam.reportportal.base.model.item.UpdateTestItemRQ;
import com.epam.reportportal.base.reporting.AttributeResource;
import com.epam.reportportal.base.reporting.BulkInfoUpdateRQ;
import com.epam.reportportal.base.reporting.FinishTestItemRQ;
import com.epam.reportportal.base.reporting.Issue;
import com.epam.reportportal.base.reporting.ParameterResource;
import com.epam.reportportal.base.reporting.StartTestItemRQ;
import com.epam.reportportal.base.reporting.UpdateItemAttributeRQ;
import com.epam.reportportal.base.ws.BaseMvcTest;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.json.JsonMapper;

/**
 * @author <a href="mailto:ihar_kahadouski@epam.com">Ihar Kahadouski</a>
 */
@Sql("/db/test-item/test-item-fill.sql")
class TestItemControllerTest extends BaseMvcTest {

  @Autowired
  private JsonMapper objectMapper;

  @Autowired
  private TestItemRepository testItemRepository;

  @Autowired
  private LaunchRepository launchRepository;

  @Autowired
  private ApplicationEvents applicationEvents;

  @PersistenceContext
  private EntityManager entityManager;

  @Test
  void startRootItemPositive() throws Exception {
    StartTestItemRQ rq = new StartTestItemRQ();
    rq.setLaunchUuid("a7b66ef2-db30-4db7-94df-f5f7786b398a");
    rq.setName("RootItem");
    rq.setType("SUITE");
    rq.setParameters(getParameters());
    rq.setUniqueId(UUID.randomUUID().toString());
    rq.setStartTime(Instant.now());
    mockMvc.perform(post(DEFAULT_PROJECT_BASE_URL + "/item/").contentType(APPLICATION_JSON)
            .content(objectMapper.writeValueAsBytes(rq)).with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isCreated());
  }

  @Test
  void startRootItemWithoutUuid() throws Exception {
    StartTestItemRQ rq = new StartTestItemRQ();
    rq.setLaunchUuid("a7b66ef2-db30-4db7-94df-f5f7786b398a");
    rq.setName("RootItem");
    rq.setType("SUITE");
    rq.setParameters(getParameters());
    rq.setStartTime(Instant.now());
    mockMvc.perform(post(SUPERADMIN_PROJECT_BASE_URL + "/item").contentType(APPLICATION_JSON)
            .content(objectMapper.writeValueAsBytes(rq)).with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isCreated());
  }

  @Test
  void startChildItemPositive() throws Exception {
    StartTestItemRQ rq = new StartTestItemRQ();
    rq.setLaunchUuid("a7b66ef2-db30-4db7-94df-f5f7786b398a");
    rq.setName("ChildItem");
    rq.setType("TEST");
    rq.setUniqueId(UUID.randomUUID().toString());
    rq.setParameters(getParameters());
    rq.setStartTime(Instant.now());
    mockMvc.perform(
        post(DEFAULT_PROJECT_BASE_URL + "/item/0f7ca5bc-cfae-4cc1-9682-e59c2860131e").content(
                objectMapper.writeValueAsBytes(rq)).contentType(APPLICATION_JSON)
            .with(token(oAuthHelper.getDefaultToken()))).andExpect(status().isCreated());
  }

  @Test
  void startChildItemWithoutUuid() throws Exception {
    StartTestItemRQ rq = new StartTestItemRQ();
    rq.setLaunchUuid("a7b66ef2-db30-4db7-94df-f5f7786b398a");
    rq.setName("ChildItem");
    rq.setType("TEST");
    rq.setParameters(getParameters());
    rq.setStartTime(Instant.now());
    mockMvc.perform(
        post(DEFAULT_PROJECT_BASE_URL + "/item/0f7ca5bc-cfae-4cc1-9682-e59c2860131e").content(
                objectMapper.writeValueAsBytes(rq)).contentType(APPLICATION_JSON)
            .with(token(oAuthHelper.getDefaultToken()))).andExpect(status().isCreated());
  }

  @Test
  void finishTestItemPositive() throws Exception {
    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setLaunchUuid(UUID.randomUUID().toString());
    rq.setEndTime(Instant.now());
    rq.setStatus("PASSED");
    mockMvc.perform(
        put(DEFAULT_PROJECT_BASE_URL + "/item/0f7ca5bc-cfae-4cc1-9682-e59c2860131e").content(
                objectMapper.writeValueAsBytes(rq)).contentType(APPLICATION_JSON)
            .with(token(oAuthHelper.getDefaultToken()))).andExpect(status().isOk());
  }

  @Test
  void finishRootTestItemWithoutStatus() throws Exception {
    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setLaunchUuid(UUID.randomUUID().toString());
    rq.setEndTime(Instant.now());
    mockMvc.perform(
        put(DEFAULT_PROJECT_BASE_URL + "/item/0f7ca5bc-cfae-4cc1-9682-e59c2860131e").content(
                objectMapper.writeValueAsBytes(rq)).contentType(APPLICATION_JSON)
            .with(token(oAuthHelper.getDefaultToken()))).andExpect(status().isOk());
  }

  @Test
  void finishTestItemWithFailedStatus() throws Exception {
    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setLaunchUuid(UUID.randomUUID().toString());
    rq.setEndTime(Instant.now());
    rq.setStatus("FAILED");
    Issue issue = new Issue();
    issue.setIssueType("pb001");
    rq.setIssue(issue);
    mockMvc.perform(
        put(SUPERADMIN_PROJECT_BASE_URL + "/item/3ab067e5-537b-45ff-9605-843ab695c96a").content(
                objectMapper.writeValueAsBytes(rq)).contentType(APPLICATION_JSON)
            .with(token(oAuthHelper.getSuperadminToken()))).andExpect(status().isOk());
  }

  @Test
  void finishTestItemWithoutIssueType() throws Exception {
    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setLaunchUuid(UUID.randomUUID().toString());
    rq.setEndTime(Instant.now());
    rq.setStatus("FAILED");
    mockMvc.perform(
        put(SUPERADMIN_PROJECT_BASE_URL + "/item/3ab067e5-537b-45ff-9605-843ab695c96a").content(
                objectMapper.writeValueAsBytes(rq)).contentType(APPLICATION_JSON)
            .with(token(oAuthHelper.getSuperadminToken()))).andExpect(status().isOk());
  }

  @Test
  void getSuggestedItemsAnalyzerNotDeployed() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL + "/item/suggest/1").with(
            token(oAuthHelper.getDefaultToken()))).andExpect(
            result -> assertTrue(result.getResolvedException() instanceof ReportPortalException))
        .andExpect(result -> assertEquals(
            "Impossible interact with integration. There are no analyzer services with suggest items support deployed.",
            result.getResolvedException().getMessage()
        ));
  }

  @Test
  void getTestItemPositive() throws Exception {
    mockMvc.perform(
            get(DEFAULT_PROJECT_BASE_URL + "/item/1").with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isOk());
  }

  @Test
  void getTestItemStringPositive() throws Exception {
    mockMvc.perform(
        get(DEFAULT_PROJECT_BASE_URL + "/item/0f7ca5bc-cfae-4cc1-9682-e59c2860131e").with(
            token(oAuthHelper.getDefaultToken()))).andExpect(status().isOk());
  }

  @Test
  void getTestItemRetryPositive() throws Exception {
    mockMvc.perform(
            get(DEFAULT_PROJECT_BASE_URL + "/item/7").with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isOk());
  }

  @Test
  void getTestItemRetryStringPositive() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL + "/item/3ab067e5-537b-45ff-9605-retry").with(
        token(oAuthHelper.getDefaultToken()))).andExpect(status().isOk());
  }

  @Test
  void getTestItemUuidPositiveTimestamp() throws Exception {
    mockMvc.perform(
            get(DEFAULT_PROJECT_BASE_URL + "/item/uuid/0f7ca5bc-cfae-4cc1-9682-e59c2860131e").with(
                token(oAuthHelper.getDefaultToken()))).andExpect(status().isOk())
        .andExpect(jsonPath("$.startTime").exists())
        .andExpect(jsonPath("$.startTime").isNumber());
  }

  @Test
  void getTestItemUuidPositive() throws Exception {
    mockMvc.perform(
            get(DEFAULT_PROJECT_BASE_URL + "/item/uuid/0f7ca5bc-cfae-4cc1-9682-e59c2860131e").with(
                    token(oAuthHelper.getDefaultToken()))
                .header("Accept", "application/x.reportportal.test.v2+json"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.startTime").exists())
        .andExpect(jsonPath("$.startTime").value(matchesPattern(
            "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?(Z|[+-]\\d{2}:\\d{2})$")));
  }

  @Test
  void getTestItemsPositive() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL + "/item?filter.eq.launchId=1").with(
        token(oAuthHelper.getDefaultToken()))).andExpect(status().isOk());
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "filter.eq.type=STEP&sort=endTime,ASC",
      "filter.eq.type=STEP&sort=duration,ASC",
      "filter.in.status=PASSED,FAILED&sort=endTime,ASC",
      "filter.in.status=PASSED,FAILED&sort=duration,DESC",
      "filter.has.compositeAttribute=key:value&sort=endTime,ASC"
  })
  void getTestItemsSortedByResultField(String query) throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL + "/item?filter.eq.launchId=1&" + query).with(
            token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isOk());
  }

  @Test
  void searchTestItemsWithoutNameOrAttributeReturnsBadRequest() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL + "/item/search").with(
            token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value(
            "Error in handled Request. Please, check specified parameters: 'Provide either 'filter.has.compositeAttribute' or 'filter.swt.name'.'"));
  }

  @Test
  void searchTestItemsByNamePrefixReturnsOk() throws Exception {
    mockMvc.perform(
            get(DEFAULT_PROJECT_BASE_URL + "/item/search?filter.swt.name=child&size=10").with(
                token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(jsonPath("$.content", hasSize(3)));
  }

  @Test
  void getTestItemsBadProvider() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL + "/item/v2?providerType=bad").with(
        token(oAuthHelper.getDefaultToken()))).andExpect(status().isBadRequest());
  }

  @Test
  void getTestItemsLaunchProvider() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL + "/item/v2?providerType=launch&launchId=1").with(
        token(oAuthHelper.getDefaultToken()))).andExpect(status().isOk());
  }

  @Test
  void getTestItemsLaunchProviderMissedParam() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL + "/item/v2?providerType=launch").with(
        token(oAuthHelper.getDefaultToken()))).andExpect(status().isBadRequest());
  }

  @Test
  void getTestItemsFilterProvider() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL
        + "/item/v2?providerType=filter&filterId=1&launchesLimit=10").with(
        token(oAuthHelper.getDefaultToken()))).andExpect(status().isOk());
  }

  @Test
  void getTestItemsFilterProviderMissedParam() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL + "/item/v2?providerType=filter").with(
        token(oAuthHelper.getDefaultToken()))).andExpect(status().isBadRequest());
  }

  @Test
  void getTestItemsWidgetProvider() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL + "/item/v2?providerType=widget").with(
        token(oAuthHelper.getDefaultToken()))).andExpect(status().isBadRequest());
  }

  @Test
  void getTestItemBySpecifiedIds() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL + "/item/items?ids=1,2,3").with(
        token(oAuthHelper.getDefaultToken()))).andExpect(status().isOk());
  }

  @Test
  void deleteTestItemPositive() throws Exception {
    mockMvc.perform(
            delete(DEFAULT_PROJECT_BASE_URL + "/item/2").with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isOk());
  }

  @Test
  void deleteTestItemBySpecifiedIds() throws Exception {
    mockMvc.perform(delete(DEFAULT_PROJECT_BASE_URL + "/item?ids=2,3").with(
        token(oAuthHelper.getDefaultToken()))).andExpect(status().isOk());
  }

  @Test
  void getAccumulatedStatisticsByFilter() throws Exception {
    mockMvc.perform(
        get(DEFAULT_PROJECT_BASE_URL + "/item/statistics?providerType=launch&launchId=1").with(
            token(oAuthHelper.getDefaultToken()))).andExpect(status().isOk());
  }

  @Test
  void getItemHistoryByParentIdPositive() throws Exception {
    mockMvc.perform(
        get(DEFAULT_PROJECT_BASE_URL + "/item/history?filter.eq.parentId=1&historyDepth=3").with(
            token(oAuthHelper.getDefaultToken()))).andExpect(status().isOk());
  }

  @Test
  void getItemHistoryByLaunchIdPositive() throws Exception {
    mockMvc.perform(
        get(SUPERADMIN_PROJECT_BASE_URL + "/item/history?filter.eq.launchId=1&historyDepth=3").with(
            token(oAuthHelper.getSuperadminToken()))).andExpect(status().isOk());
  }

  @Test
  void getItemHistoryByFilterIdPositive() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL
        + "/item/history?filterId=1&launchesLimit=10&historyDepth=3").with(
        token(oAuthHelper.getDefaultToken()))).andExpect(status().isOk());
  }

  @Test
  void updateTestItemPositive() throws Exception {
    UpdateTestItemRQ rq = new UpdateTestItemRQ();
    rq.setDescription("updated");
    rq.setAttributes(Sets.newHashSet(new AttributeResource("test", "test")));
    mockMvc.perform(
            put(DEFAULT_PROJECT_BASE_URL + "/item/1/update").with(token(oAuthHelper.getDefaultToken()))
                .contentType(APPLICATION_JSON).content(objectMapper.writeValueAsBytes(rq)))
        .andExpect(status().isOk());
  }

  @Test
  void handleSuggestChooseAnalyzerNotDeployed() throws Exception {
    SuggestInfo suggestInfo = new SuggestInfo();
    suggestInfo.setTestItem(1L);
    mockMvc.perform(put(DEFAULT_PROJECT_BASE_URL + "/item/suggest/choice").with(
                token(oAuthHelper.getDefaultToken())).contentType(APPLICATION_JSON)
            .content(objectMapper.writeValueAsBytes(Lists.newArrayList(suggestInfo)))).andExpect(
            result -> assertTrue(result.getResolvedException() instanceof ReportPortalException))
        .andExpect(result -> assertEquals(
            "Impossible interact with integration. There are no analyzer services with suggest items support deployed.",
            result.getResolvedException().getMessage()
        ));
  }

  @Test
  void getTickets() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL + "/item/ticket/ids?launch=1&term=ticket").with(
        token(oAuthHelper.getDefaultToken()))).andExpect(status().isOk());
  }

  @Test
  void getAttributeKeys() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL
        + "/item/attribute/keys?launch=1&filter.cnt.attributeKey=bro").with(
        token(oAuthHelper.getDefaultToken()))).andExpect(status().isOk());
  }

  @Test
  void getAttributeKeysForProject() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL
        + "/item/attribute/keys/all?filterId=1&launchesLimit=600&isLatest=false&filter.cnt.attributeKey=bro").with(
        token(oAuthHelper.getDefaultToken()))).andExpect(status().isOk());
  }

  @Test
  void getAttributeValues() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL
        + "/item/attribute/values?launch=1&filter.cnt.attributeValue=lin").with(
        token(oAuthHelper.getDefaultToken()))).andExpect(status().isOk());
  }

  @Test
  void getAttributeKeysByProjectId() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL
        + "/item/step/attribute/keys?filter.eq.name=test launch&filter.cnt.attributeKey=bro").with(
        token(oAuthHelper.getDefaultToken()))).andExpect(status().isOk());
  }

  @Test
  void getAttributeValuesByKeyAndProjectId() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL
        + "/item/step/attribute/values?filter.eq.name=test launch&filter.cnt.attributeValue=lin").with(
        token(oAuthHelper.getDefaultToken()))).andExpect(status().isOk());
  }

  @Test
  void defineTestItemIssue() throws Exception {
    DefineIssueRQ rq = new DefineIssueRQ();
    IssueDefinition issueDefinition = new IssueDefinition();
    issueDefinition.setId(3L);
    Issue issue = new Issue();
    issue.setIssueType("pb001");
    issue.setIgnoreAnalyzer(false);
    issueDefinition.setIssue(issue);
    rq.setIssues(Collections.singletonList(issueDefinition));
    mockMvc.perform(
            put(DEFAULT_PROJECT_BASE_URL + "/item").with(token(oAuthHelper.getDefaultToken()))
                .contentType(APPLICATION_JSON).content(objectMapper.writeValueAsBytes(rq)))
        .andExpect(status().isOk());
  }

  @Test
  void defineTestItemIssueNegative() throws Exception {
    DefineIssueRQ rq = new DefineIssueRQ();
    IssueDefinition issueDefinition = new IssueDefinition();
    issueDefinition.setId(100L);
    Issue issue = new Issue();
    issue.setIssueType("pb001");
    issue.setIgnoreAnalyzer(false);
    issueDefinition.setIssue(issue);
    rq.setIssues(Collections.singletonList(issueDefinition));
    mockMvc.perform(
            put(DEFAULT_PROJECT_BASE_URL + "/item").with(token(oAuthHelper.getDefaultToken()))
                .contentType(APPLICATION_JSON).content(objectMapper.writeValueAsBytes(rq)))
        .andExpect(status().isBadRequest());
  }

  @Test
  void finishTestItemWithLinkedTicketsBadTicketId() throws Exception {
    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setLaunchUuid("334d153c-8f9c-4dff-8627-47dd003bee0f");
    rq.setEndTime(Instant.now());
    rq.setStatus("FAILED");

    Issue.ExternalSystemIssue ticket = new Issue.ExternalSystemIssue();
    ticket.setBtsUrl("jira.com");
    ticket.setBtsProject("project");
    ticket.setUrl("https://example.com/NEWTICKET1");

    Issue issue = new Issue();
    issue.setIssueType("pb001");
    issue.setIgnoreAnalyzer(false);
    issue.setExternalSystemIssues(Sets.newHashSet(ticket));

    rq.setIssue(issue);

    mockMvc.perform(
        put(SUPERADMIN_PROJECT_BASE_URL + "/item/3ab067e5-537b-45ff-9605-843ab695c96a").content(
                objectMapper.writeValueAsBytes(rq)).contentType(APPLICATION_JSON)
            .with(token(oAuthHelper.getSuperadminToken()))).andExpect(status().isBadRequest());
  }

  @Test
  void finishTestItemWithLinkedTicketsBadBtsUrl() throws Exception {
    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setLaunchUuid("334d153c-8f9c-4dff-8627-47dd003bee0f");
    rq.setEndTime(Instant.now());
    rq.setStatus("FAILED");

    Issue.ExternalSystemIssue ticket = new Issue.ExternalSystemIssue();
    ticket.setBtsProject("project");
    ticket.setTicketId("ticket1");
    ticket.setUrl("https://example.com/NEWTICKET1");

    Issue issue = new Issue();
    issue.setIssueType("pb001");
    issue.setIgnoreAnalyzer(false);
    issue.setExternalSystemIssues(Sets.newHashSet(ticket));

    rq.setIssue(issue);

    mockMvc.perform(
        put(SUPERADMIN_PROJECT_BASE_URL + "/item/3ab067e5-537b-45ff-9605-843ab695c96a").content(
                objectMapper.writeValueAsBytes(rq)).contentType(APPLICATION_JSON)
            .with(token(oAuthHelper.getSuperadminToken()))).andExpect(status().isBadRequest());
  }

  @Test
  void finishTestItemWithLinkedTicketsBadBtsProject() throws Exception {
    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setLaunchUuid("334d153c-8f9c-4dff-8627-47dd003bee0f");
    rq.setEndTime(Instant.now());
    rq.setStatus("FAILED");

    Issue.ExternalSystemIssue ticket = new Issue.ExternalSystemIssue();
    ticket.setBtsUrl("jira.com");
    ticket.setTicketId("ticket1");
    ticket.setUrl("https://example.com/NEWTICKET1");

    Issue issue = new Issue();
    issue.setIssueType("pb001");
    issue.setIgnoreAnalyzer(false);
    issue.setExternalSystemIssues(Sets.newHashSet(ticket));

    rq.setIssue(issue);

    mockMvc.perform(
        put(SUPERADMIN_PROJECT_BASE_URL + "/item/3ab067e5-537b-45ff-9605-843ab695c96a").content(
                objectMapper.writeValueAsBytes(rq)).contentType(APPLICATION_JSON)
            .with(token(oAuthHelper.getSuperadminToken()))).andExpect(status().isBadRequest());
  }

  @Test
  void finishTestItemWithLinkedTicketsBadUrl() throws Exception {
    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setLaunchUuid("334d153c-8f9c-4dff-8627-47dd003bee0f");
    rq.setEndTime(Instant.now());
    rq.setStatus("FAILED");

    Issue.ExternalSystemIssue ticket = new Issue.ExternalSystemIssue();
    ticket.setBtsUrl("jira.com");
    ticket.setBtsProject("project");
    ticket.setTicketId("ticket1");

    Issue issue = new Issue();
    issue.setIssueType("pb001");
    issue.setIgnoreAnalyzer(false);
    issue.setExternalSystemIssues(Sets.newHashSet(ticket));

    rq.setIssue(issue);

    mockMvc.perform(
        put(SUPERADMIN_PROJECT_BASE_URL + "/item/3ab067e5-537b-45ff-9605-843ab695c96a").content(
                objectMapper.writeValueAsBytes(rq)).contentType(APPLICATION_JSON)
            .with(token(oAuthHelper.getSuperadminToken()))).andExpect(status().isBadRequest());
  }

  @Test
  void finishTestItemWithEmptyLinkedTickets() throws Exception {
    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setLaunchUuid("334d153c-8f9c-4dff-8627-47dd003bee0f");
    rq.setEndTime(Instant.now());
    rq.setStatus("FAILED");

    Issue issue = new Issue();
    issue.setIssueType("pb001");
    issue.setIgnoreAnalyzer(false);
    issue.setExternalSystemIssues(Sets.newHashSet());

    rq.setIssue(issue);

    mockMvc.perform(
        put(SUPERADMIN_PROJECT_BASE_URL + "/item/3ab067e5-537b-45ff-9605-843ab695c96a").content(
                objectMapper.writeValueAsBytes(rq)).contentType(APPLICATION_JSON)
            .with(token(oAuthHelper.getSuperadminToken()))).andExpect(status().isOk());
  }

  @Test
  void finishTestItemWithLinkedTickets() throws Exception {
    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setLaunchUuid("334d153c-8f9c-4dff-8627-47dd003bee0f");
    rq.setEndTime(Instant.now());
    rq.setStatus("FAILED");

    Issue.ExternalSystemIssue ticket = new Issue.ExternalSystemIssue();
    ticket.setBtsUrl("jira.com");
    ticket.setBtsProject("project");
    ticket.setTicketId("ticket1");
    ticket.setUrl("https://example.com/NEWTICKET1");

    Issue issue = new Issue();
    issue.setIssueType("pb001");
    issue.setIgnoreAnalyzer(false);
    issue.setExternalSystemIssues(Sets.newHashSet(ticket));

    rq.setIssue(issue);

    mockMvc.perform(
        put(SUPERADMIN_PROJECT_BASE_URL + "/item/3ab067e5-537b-45ff-9605-843ab695c96a").content(
                objectMapper.writeValueAsBytes(rq)).contentType(APPLICATION_JSON)
            .with(token(oAuthHelper.getSuperadminToken()))).andExpect(status().isOk());
  }

  @Test
  void linkExternalIssues() throws Exception {
    LinkExternalIssueRQ rq = new LinkExternalIssueRQ();
    rq.setTestItemIds(Collections.singletonList(3L));
    Issue.ExternalSystemIssue issue = new Issue.ExternalSystemIssue();
    issue.setBtsUrl("jira.com");
    issue.setBtsProject("project");
    issue.setTicketId("ticket1");
    issue.setUrl("https://example.com/NEWTICKET1");
    rq.setIssues(Collections.singletonList(issue));
    mockMvc.perform(put(DEFAULT_PROJECT_BASE_URL + "/item/issue/link").with(
            token(oAuthHelper.getDefaultToken())).content(objectMapper.writeValueAsBytes(rq))
        .contentType(APPLICATION_JSON)).andExpect(status().isOk());
  }

  @Test
  void linkExternalIssueNegative() throws Exception {
    LinkExternalIssueRQ rq = new LinkExternalIssueRQ();
    rq.setTestItemIds(Collections.singletonList(2L));
    Issue.ExternalSystemIssue issue = new Issue.ExternalSystemIssue();
    issue.setBtsUrl("jira.com");
    issue.setBtsProject("project");
    issue.setTicketId("ticket1");
    issue.setUrl("https://example.com/NEWTICKET1");
    rq.setIssues(Collections.singletonList(issue));
    mockMvc.perform(put(DEFAULT_PROJECT_BASE_URL + "/item/issue/link").with(
            token(oAuthHelper.getDefaultToken())).content(objectMapper.writeValueAsBytes(rq))
        .contentType(APPLICATION_JSON)).andExpect(status().isBadRequest());
  }

  @Test
  void unlinkExternalIssues() throws Exception {
    UnlinkExternalIssueRQ rq = new UnlinkExternalIssueRQ();
    rq.setTestItemIds(Collections.singletonList(3L));
    rq.setTicketIds(Collections.singletonList("ticket"));
    mockMvc.perform(put(DEFAULT_PROJECT_BASE_URL + "/item/issue/unlink").with(
            token(oAuthHelper.getDefaultToken())).contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(rq))).andExpect(status().isOk());
  }

  @Test
  void unlinkExternalIssuesNegative() throws Exception {
    UnlinkExternalIssueRQ rq = new UnlinkExternalIssueRQ();
    rq.setTestItemIds(Collections.singletonList(2L));
    rq.setTicketIds(Collections.singletonList("ticket"));
    mockMvc.perform(put(DEFAULT_PROJECT_BASE_URL + "/item/issue/unlink").with(
            token(oAuthHelper.getDefaultToken())).contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(rq))).andExpect(status().isBadRequest());
  }

  @Test
  @Sql({"/db/test-item/test-item-fill.sql", "/db/test-item/item-ticket-identity-fill.sql"})
  void linkSameTicketIdFromAnotherTrackerCreatesSeparateTicket() throws Exception {
    linkTicket(List.of(3L), externalIssue("ZZREPRO-1", "https://alpha.example.com"));
    entityManager.flush();
    linkTicket(List.of(6L), externalIssue("ZZREPRO-1", "https://beta.example.com"));
    entityManager.flush();
    entityManager.clear();

    assertEquals(2L, countTickets("ZZREPRO-1"));
    assertEquals(List.of("https://alpha.example.com"), linkedBtsUrls(3L));
    assertEquals(List.of("https://beta.example.com"), linkedBtsUrls(6L));
  }

  @Test
  @Sql({"/db/test-item/test-item-fill.sql", "/db/test-item/item-ticket-identity-fill.sql"})
  void linkSameTicketFromSameTrackerReusesTicket() throws Exception {
    linkTicket(List.of(3L), externalIssue("ZZREPRO-1", "https://alpha.example.com"));
    entityManager.flush();
    linkTicket(List.of(6L), externalIssue("ZZREPRO-1", "https://alpha.example.com"));
    entityManager.flush();
    entityManager.clear();

    assertEquals(1L, countTickets("ZZREPRO-1"));
    assertEquals(linkedTicketRowIds(3L), linkedTicketRowIds(6L));
  }

  @Test
  @Sql({"/db/test-item/test-item-fill.sql", "/db/test-item/item-ticket-identity-fill.sql"})
  void defineIssueWithSameTicketReusesTicket() throws Exception {
    linkTicket(List.of(3L, 6L), externalIssue("ZZREPRO-3", "https://alpha.example.com"));
    entityManager.flush();
    List<Long> sharedTicket = linkedTicketRowIds(3L);

    defineIssueWithTicket(6L, externalIssue("ZZREPRO-3", "https://alpha.example.com"));
    entityManager.flush();
    entityManager.clear();

    assertEquals(1L, countTickets("ZZREPRO-3"));
    assertEquals(sharedTicket, linkedTicketRowIds(3L));
    assertEquals(sharedTicket, linkedTicketRowIds(6L));
  }

  @Test
  @Sql({"/db/test-item/test-item-fill.sql", "/db/test-item/item-ticket-identity-fill.sql"})
  void defineIssueWithTicketFromAnotherTrackerKeepsOtherItemsTicket() throws Exception {
    linkTicket(List.of(3L, 6L), externalIssue("ZZREPRO-2", "https://alpha.example.com"));
    entityManager.flush();
    List<Long> sharedTicket = linkedTicketRowIds(3L);
    assertEquals(sharedTicket, linkedTicketRowIds(6L));

    defineIssueWithTicket(6L, externalIssue("ZZREPRO-2", "https://beta.example.com"));
    entityManager.flush();
    entityManager.clear();

    assertEquals(sharedTicket, linkedTicketRowIds(3L));
    assertEquals(List.of("https://alpha.example.com"), linkedBtsUrls(3L));
    assertEquals(List.of("https://alpha.example.com/browse/ZZREPRO-2"), linkedUrls(3L));
    assertEquals(List.of("https://beta.example.com"), linkedBtsUrls(6L));
    assertEquals(2L, countTickets("ZZREPRO-2"));
  }

  private void linkTicket(List<Long> itemIds, Issue.ExternalSystemIssue ticket) throws Exception {
    LinkExternalIssueRQ rq = new LinkExternalIssueRQ();
    rq.setTestItemIds(itemIds);
    rq.setIssues(Lists.newArrayList(ticket));
    mockMvc.perform(put(DEFAULT_PROJECT_BASE_URL + "/item/issue/link").with(
            token(oAuthHelper.getDefaultToken())).content(objectMapper.writeValueAsBytes(rq))
        .contentType(APPLICATION_JSON)).andExpect(status().isOk());
  }

  private void defineIssueWithTicket(Long itemId, Issue.ExternalSystemIssue ticket)
      throws Exception {
    DefineIssueRQ rq = new DefineIssueRQ();
    IssueDefinition issueDefinition = new IssueDefinition();
    issueDefinition.setId(itemId);
    Issue issue = new Issue();
    issue.setIssueType("pb001");
    issue.setIgnoreAnalyzer(false);
    issue.setExternalSystemIssues(Sets.newHashSet(ticket));
    issueDefinition.setIssue(issue);
    rq.setIssues(Collections.singletonList(issueDefinition));
    mockMvc.perform(
            put(DEFAULT_PROJECT_BASE_URL + "/item").with(token(oAuthHelper.getDefaultToken()))
                .contentType(APPLICATION_JSON).content(objectMapper.writeValueAsBytes(rq)))
        .andExpect(status().isOk());
  }

  private static Issue.ExternalSystemIssue externalIssue(String ticketId, String btsUrl) {
    Issue.ExternalSystemIssue issue = new Issue.ExternalSystemIssue();
    issue.setTicketId(ticketId);
    issue.setBtsUrl(btsUrl);
    issue.setBtsProject("project");
    issue.setUrl(btsUrl + "/browse/" + ticketId);
    return issue;
  }

  private long countTickets(String ticketId) {
    return ((Number) entityManager.createNativeQuery(
            "SELECT count(*) FROM ticket WHERE ticket_id = :ticketId")
        .setParameter("ticketId", ticketId).getSingleResult()).longValue();
  }

  private List<Long> linkedTicketRowIds(Long itemId) {
    return ((List<?>) entityManager.createNativeQuery(
            "SELECT ticket_id FROM issue_ticket WHERE issue_id = :itemId ORDER BY ticket_id")
        .setParameter("itemId", itemId).getResultList()).stream()
        .map(it -> ((Number) it).longValue()).toList();
  }

  private List<String> linkedBtsUrls(Long itemId) {
    return linkedTicketColumn(itemId, "bts_url");
  }

  private List<String> linkedUrls(Long itemId) {
    return linkedTicketColumn(itemId, "url");
  }

  @SuppressWarnings("unchecked")
  private List<String> linkedTicketColumn(Long itemId, String column) {
    return (List<String>) entityManager.createNativeQuery("SELECT t." + column
            + " FROM ticket t JOIN issue_ticket it ON it.ticket_id = t.id"
            + " WHERE it.issue_id = :itemId ORDER BY t.id")
        .setParameter("itemId", itemId).getResultList();
  }

  private List<ParameterResource> getParameters() {
    ParameterResource parameters = new ParameterResource();
    parameters.setKey("CardNumber");
    parameters.setValue("4444333322221111");
    ParameterResource parameters1 = new ParameterResource();
    parameters1.setKey("Stars");
    parameters1.setValue("2 stars");
    return ImmutableList.<ParameterResource>builder().add(parameters).add(parameters1).build();
  }

  @Test
  void getItemsByAdmin() throws Exception {
    mockMvc.perform(get(SUPERADMIN_PROJECT_BASE_URL + "/item/items?ids=1,2,4").with(
            token(oAuthHelper.getSuperadminToken()))).andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(3)));
  }

  @Sql("/db/test-item/item-change-status-from-passed.sql")
  @Test
  void changeStatusFromPassedToFailed() throws Exception {
    UpdateTestItemRQ request = new UpdateTestItemRQ();
    request.setStatus("failed");

    mockMvc.perform(put(SUPERADMIN_PROJECT_BASE_URL + "/item/6/update").with(
            token(oAuthHelper.getSuperadminToken())).contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(request))).andExpect(status().isOk());

    Optional<TestItem> updatedItem = testItemRepository.findById(6L);

    assertTrue(updatedItem.isPresent());
    assertEquals(StatusEnum.FAILED, updatedItem.get().getItemResults().getStatus());
    assertEquals(
        StatusEnum.FAILED,
        testItemRepository.findById(updatedItem.get().getParentId()).get().getItemResults()
            .getStatus()
    );

    Launch launch = launchRepository.findById(updatedItem.get().getLaunchId()).get();
    assertEquals(StatusEnum.FAILED, launch.getStatus());

    List<TestItemStatusChangedEvent> events = applicationEvents.stream(
        TestItemStatusChangedEvent.class).toList();
    assertEquals(2, events.size());
  }

  @Sql("/db/test-item/item-change-status-from-passed.sql")
  @Test
  void changeStatusFromPassedToSkipped() throws Exception {
    UpdateTestItemRQ request = new UpdateTestItemRQ();
    request.setStatus("skipped");

    mockMvc.perform(put(SUPERADMIN_PROJECT_BASE_URL + "/item/6/update").with(
            token(oAuthHelper.getSuperadminToken())).contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(request))).andExpect(status().isOk());

    Optional<TestItem> updatedItem = testItemRepository.findById(6L);
    assertTrue(updatedItem.isPresent());
    assertEquals(StatusEnum.SKIPPED, updatedItem.get().getItemResults().getStatus());
    assertEquals(
        TestItemIssueGroup.TO_INVESTIGATE,
        updatedItem.get().getItemResults().getIssue().getIssueType().getIssueGroup()
            .getTestItemIssueGroup()
    );
    assertEquals(
        StatusEnum.FAILED,
        testItemRepository.findById(updatedItem.get().getParentId()).get().getItemResults()
            .getStatus()
    );

    Launch launch = launchRepository.findById(updatedItem.get().getLaunchId()).get();
    assertEquals(StatusEnum.FAILED, launch.getStatus());

    List<TestItemStatusChangedEvent> events = applicationEvents.stream(
        TestItemStatusChangedEvent.class).toList();
    assertEquals(2, events.size());
  }

  @Sql("/db/test-item/item-change-status-from-passed.sql")
  @Test
  void changeStatusFromPassedToSkippedWithoutIssue() throws Exception {
    UpdateTestItemRQ request = new UpdateTestItemRQ();
    request.setStatus("skipped");

    mockMvc.perform(put(SUPERADMIN_PROJECT_BASE_URL + "/item/9/update").with(
            token(oAuthHelper.getSuperadminToken())).contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(request))).andExpect(status().isOk());

    Optional<TestItem> updatedItem = testItemRepository.findById(9L);
    assertTrue(updatedItem.isPresent());
    assertEquals(StatusEnum.SKIPPED, updatedItem.get().getItemResults().getStatus());
    assertNull(updatedItem.get().getItemResults().getIssue());
    assertEquals(
        StatusEnum.FAILED,
        testItemRepository.findById(updatedItem.get().getParentId()).get().getItemResults()
            .getStatus()
    );

    Launch launch = launchRepository.findById(updatedItem.get().getLaunchId()).get();
    assertEquals(StatusEnum.FAILED, launch.getStatus());

    List<TestItemStatusChangedEvent> events = applicationEvents.stream(
        TestItemStatusChangedEvent.class).toList();
    assertEquals(2, events.size());
  }

  @Sql("/db/test-item/item-change-status-from-passed.sql")
  @Test
  void finishChildTestItemWithFailedStatusWithFinishedParentWithPassedStatus() throws Exception {
    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setLaunchUuid(UUID.randomUUID().toString());
    rq.setEndTime(Instant.now());
    rq.setStatus("FAILED");
    Issue issue = new Issue();
    issue.setIssueType("pb001");
    rq.setIssue(issue);

    Optional<TestItem> updatedItem = testItemRepository.findById(11L);
    assertTrue(updatedItem.isPresent());
    assertEquals(StatusEnum.IN_PROGRESS, updatedItem.get().getItemResults().getStatus());

    mockMvc.perform(put(SUPERADMIN_PROJECT_BASE_URL + "/item/uuid_s_2_9").content(
            objectMapper.writeValueAsBytes(rq)).contentType(APPLICATION_JSON)
        .with(token(oAuthHelper.getSuperadminToken()))).andExpect(status().isOk());

    updatedItem = testItemRepository.findById(11L);
    assertTrue(updatedItem.isPresent());
    assertEquals(StatusEnum.FAILED, updatedItem.get().getItemResults().getStatus());
    assertEquals(
        TestItemIssueGroup.PRODUCT_BUG,
        updatedItem.get().getItemResults().getIssue().getIssueType().getIssueGroup()
            .getTestItemIssueGroup()
    );
    assertEquals(
        StatusEnum.PASSED,
        testItemRepository.findById(updatedItem.get().getParentId()).get().getItemResults()
            .getStatus()
    );

    Launch launch = launchRepository.findById(updatedItem.get().getLaunchId()).get();
    assertEquals(StatusEnum.PASSED, launch.getStatus());
  }

  @Sql("/db/test-item/item-change-status-from-failed.sql")
  @Test
  void changeStatusFromFailedToPassed() throws Exception {
    UpdateTestItemRQ request = new UpdateTestItemRQ();
    request.setStatus("passed");

    mockMvc.perform(put(SUPERADMIN_PROJECT_BASE_URL + "/item/6/update").with(
            token(oAuthHelper.getSuperadminToken())).contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(request))).andExpect(status().isOk());

    Optional<TestItem> updatedItem = testItemRepository.findById(6L);
    assertTrue(updatedItem.isPresent());
    assertEquals(StatusEnum.PASSED, updatedItem.get().getItemResults().getStatus());
    assertNull(updatedItem.get().getItemResults().getIssue());
    assertEquals(
        StatusEnum.PASSED,
        testItemRepository.findById(updatedItem.get().getParentId()).get().getItemResults()
            .getStatus()
    );

    Launch launch = launchRepository.findById(updatedItem.get().getLaunchId()).get();
    assertEquals(StatusEnum.PASSED, launch.getStatus());

    List<TestItemStatusChangedEvent> events = applicationEvents.stream(
        TestItemStatusChangedEvent.class).toList();
    assertEquals(2, events.size());
  }

  @Sql("/db/test-item/item-change-status-from-failed.sql")
  @Test
  void changeStatusFromFailedToSkipped() throws Exception {
    UpdateTestItemRQ request = new UpdateTestItemRQ();
    request.setStatus("skipped");

    mockMvc.perform(put(SUPERADMIN_PROJECT_BASE_URL + "/item/6/update").with(
            token(oAuthHelper.getSuperadminToken())).contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(request))).andExpect(status().isOk());

    Optional<TestItem> updatedItem = testItemRepository.findById(6L);
    assertTrue(updatedItem.isPresent());
    assertEquals(StatusEnum.SKIPPED, updatedItem.get().getItemResults().getStatus());
    assertEquals(
        TestItemIssueGroup.AUTOMATION_BUG,
        updatedItem.get().getItemResults().getIssue().getIssueType().getIssueGroup()
            .getTestItemIssueGroup()
    );
    assertEquals(
        StatusEnum.FAILED,
        testItemRepository.findById(updatedItem.get().getParentId()).get().getItemResults()
            .getStatus()
    );

    Launch launch = launchRepository.findById(updatedItem.get().getLaunchId()).get();
    assertEquals(StatusEnum.FAILED, launch.getStatus());

    List<TestItemStatusChangedEvent> events = applicationEvents.stream(
        TestItemStatusChangedEvent.class).toList();
    assertEquals(1, events.size());
  }

  @Sql("/db/test-item/item-change-status-from-skipped.sql")
  @Test
  void changeStatusFromSkippedToFailed() throws Exception {
    UpdateTestItemRQ request = new UpdateTestItemRQ();
    request.setStatus("failed");

    mockMvc.perform(put(SUPERADMIN_PROJECT_BASE_URL + "/item/6/update").with(
            token(oAuthHelper.getSuperadminToken())).contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(request))).andExpect(status().isOk());

    Optional<TestItem> updatedItem = testItemRepository.findById(6L);
    assertTrue(updatedItem.isPresent());
    assertEquals(StatusEnum.FAILED, updatedItem.get().getItemResults().getStatus());
    assertEquals(
        TestItemIssueGroup.TO_INVESTIGATE,
        updatedItem.get().getItemResults().getIssue().getIssueType().getIssueGroup()
            .getTestItemIssueGroup()
    );
    assertEquals(
        StatusEnum.FAILED,
        testItemRepository.findById(updatedItem.get().getParentId()).get().getItemResults()
            .getStatus()
    );

    Launch launch = launchRepository.findById(updatedItem.get().getLaunchId()).get();
    assertEquals(StatusEnum.FAILED, launch.getStatus());

    List<TestItemStatusChangedEvent> events = applicationEvents.stream(
        TestItemStatusChangedEvent.class).toList();
    assertEquals(1, events.size());
  }

  @Sql("/db/test-item/item-change-status-from-skipped.sql")
  @Test
  void changeStatusFromSkippedToPassed() throws Exception {
    UpdateTestItemRQ request = new UpdateTestItemRQ();
    request.setStatus("passed");

    mockMvc.perform(put(SUPERADMIN_PROJECT_BASE_URL + "/item/6/update").with(
            token(oAuthHelper.getSuperadminToken())).contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(request))).andExpect(status().isOk());

    Optional<TestItem> updatedItem = testItemRepository.findById(6L);
    assertTrue(updatedItem.isPresent());
    assertEquals(StatusEnum.PASSED, updatedItem.get().getItemResults().getStatus());
    assertNull(updatedItem.get().getItemResults().getIssue());
    assertEquals(
        StatusEnum.PASSED,
        testItemRepository.findById(updatedItem.get().getParentId()).get().getItemResults()
            .getStatus()
    );

    Launch launch = launchRepository.findById(updatedItem.get().getLaunchId()).get();
    assertEquals(StatusEnum.PASSED, launch.getStatus());

    List<TestItemStatusChangedEvent> events = applicationEvents.stream(
        TestItemStatusChangedEvent.class).toList();
    assertEquals(2, events.size());
  }

  @Sql("/db/test-item/item-change-status-from-interrupted.sql")
  @Test
  void changeStatusFromInterruptedToPassed() throws Exception {
    UpdateTestItemRQ request = new UpdateTestItemRQ();
    request.setStatus("passed");

    mockMvc.perform(put(SUPERADMIN_PROJECT_BASE_URL + "/item/6/update").with(
            token(oAuthHelper.getSuperadminToken())).contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(request))).andExpect(status().isOk());

    Optional<TestItem> updatedItem = testItemRepository.findById(6L);
    assertTrue(updatedItem.isPresent());
    assertEquals(StatusEnum.PASSED, updatedItem.get().getItemResults().getStatus());
    assertNull(updatedItem.get().getItemResults().getIssue());
    assertEquals(
        StatusEnum.PASSED,
        testItemRepository.findById(updatedItem.get().getParentId()).get().getItemResults()
            .getStatus()
    );

    Launch launch = launchRepository.findById(updatedItem.get().getLaunchId()).get();
    assertEquals(StatusEnum.PASSED, launch.getStatus());

    List<TestItemStatusChangedEvent> events = applicationEvents.stream(
        TestItemStatusChangedEvent.class).toList();
    assertEquals(2, events.size());
  }

  @Sql("/db/test-item/item-change-status-from-interrupted.sql")
  @Test
  void changeStatusFromInterruptedToSkipped() throws Exception {
    UpdateTestItemRQ request = new UpdateTestItemRQ();
    request.setStatus("skipped");

    mockMvc.perform(put(SUPERADMIN_PROJECT_BASE_URL + "/item/6/update").with(
            token(oAuthHelper.getSuperadminToken())).contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(request))).andExpect(status().isOk());

    Optional<TestItem> updatedItem = testItemRepository.findById(6L);
    assertTrue(updatedItem.isPresent());
    assertEquals(StatusEnum.SKIPPED, updatedItem.get().getItemResults().getStatus());
    assertEquals(
        TestItemIssueGroup.TO_INVESTIGATE,
        updatedItem.get().getItemResults().getIssue().getIssueType().getIssueGroup()
            .getTestItemIssueGroup()
    );
    assertEquals(
        StatusEnum.FAILED,
        testItemRepository.findById(updatedItem.get().getParentId()).get().getItemResults()
            .getStatus()
    );

    Launch launch = launchRepository.findById(updatedItem.get().getLaunchId()).get();
    assertEquals(StatusEnum.FAILED, launch.getStatus());

    List<TestItemStatusChangedEvent> events = applicationEvents.stream(
        TestItemStatusChangedEvent.class).toList();
    assertEquals(1, events.size());
  }

  @Sql("/db/test-item/item-change-status-from-interrupted.sql")
  @Test
  void changeStatusFromInterruptedToFailed() throws Exception {
    UpdateTestItemRQ request = new UpdateTestItemRQ();
    request.setStatus("failed");

    mockMvc.perform(put(SUPERADMIN_PROJECT_BASE_URL + "/item/6/update").with(
            token(oAuthHelper.getSuperadminToken())).contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(request))).andExpect(status().isOk());

    Optional<TestItem> updatedItem = testItemRepository.findById(6L);
    assertTrue(updatedItem.isPresent());
    assertEquals(StatusEnum.FAILED, updatedItem.get().getItemResults().getStatus());
    assertEquals(
        TestItemIssueGroup.TO_INVESTIGATE,
        updatedItem.get().getItemResults().getIssue().getIssueType().getIssueGroup()
            .getTestItemIssueGroup()
    );
    assertEquals(
        StatusEnum.FAILED,
        testItemRepository.findById(updatedItem.get().getParentId()).get().getItemResults()
            .getStatus()
    );

    Launch launch = launchRepository.findById(updatedItem.get().getLaunchId()).get();
    assertEquals(StatusEnum.FAILED, launch.getStatus());

    List<TestItemStatusChangedEvent> events = applicationEvents.stream(
        TestItemStatusChangedEvent.class).toList();
    assertEquals(1, events.size());
  }

  @Test
  void changeStatusNegative() throws Exception {
    UpdateTestItemRQ request = new UpdateTestItemRQ();
    request.setStatus("failed");

    mockMvc.perform(put(SUPERADMIN_PROJECT_BASE_URL + "/item/5/update").with(
            token(oAuthHelper.getSuperadminToken())).contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(request))).andExpect(status().is(400));
  }

  @Test
  void bulkUpdateItemAttributes() throws Exception {
    BulkInfoUpdateRQ request = new BulkInfoUpdateRQ();
    List<Long> launchIds = Arrays.asList(1L, 2L, 3L);
    request.setIds(launchIds);
    BulkInfoUpdateRQ.Description description = new BulkInfoUpdateRQ.Description();
    description.setAction(BulkInfoUpdateRQ.Action.CREATE);
    String comment = "created";
    description.setComment(comment);
    request.setDescription(description);
    UpdateItemAttributeRQ updateItemAttributeRQ = new UpdateItemAttributeRQ();
    updateItemAttributeRQ.setAction(BulkInfoUpdateRQ.Action.UPDATE);
    updateItemAttributeRQ.setFrom(new AttributeResource("testKey", "testValue"));
    updateItemAttributeRQ.setTo(new AttributeResource("updatedKey", "updatedValue"));
    request.setAttributes(Lists.newArrayList(updateItemAttributeRQ));

    mockMvc.perform(
            put(DEFAULT_PROJECT_BASE_URL + "/item/info").with(token(oAuthHelper.getDefaultToken()))
                .contentType(APPLICATION_JSON).content(objectMapper.writeValueAsBytes(request)))
        .andExpect(status().isOk());

    List<TestItem> items = testItemRepository.findAllById(launchIds);
    items.forEach(it -> testItemRepository.refresh(it));

    items.forEach(it -> {
      assertTrue(it.getAttributes().stream().noneMatch(
          attr -> "testKey".equals(attr.getKey()) && attr.getValue().equals("testValue")
              && !attr.isSystem()));
      assertTrue(it.getAttributes().stream().anyMatch(
          attr -> "updatedKey".equals(attr.getKey()) && attr.getValue().equals("updatedValue")
              && !attr.isSystem()));
      assertEquals(comment, it.getDescription());
    });
  }

  @Test
  void bulkCreateAttributes() throws Exception {
    BulkInfoUpdateRQ request = new BulkInfoUpdateRQ();
    List<Long> launchIds = Arrays.asList(1L, 2L, 3L);
    request.setIds(launchIds);
    BulkInfoUpdateRQ.Description description = new BulkInfoUpdateRQ.Description();
    description.setAction(BulkInfoUpdateRQ.Action.UPDATE);
    String comment = "updated";
    description.setComment(comment);
    request.setDescription(description);
    UpdateItemAttributeRQ updateItemAttributeRQ = new UpdateItemAttributeRQ();
    updateItemAttributeRQ.setAction(BulkInfoUpdateRQ.Action.CREATE);
    updateItemAttributeRQ.setTo(new AttributeResource("createdKey", "createdValue"));
    request.setAttributes(Lists.newArrayList(updateItemAttributeRQ));

    mockMvc.perform(
            put(DEFAULT_PROJECT_BASE_URL + "/item/info").with(token(oAuthHelper.getDefaultToken()))
                .contentType(APPLICATION_JSON).content(objectMapper.writeValueAsBytes(request)))
        .andExpect(status().isOk());

    List<TestItem> items = testItemRepository.findAllById(launchIds);
    items.forEach(it -> testItemRepository.refresh(it));

    items.forEach(it -> {
      assertTrue(it.getAttributes().stream().anyMatch(
          attr -> "createdKey".equals(attr.getKey()) && attr.getValue().equals("createdValue")
              && !attr.isSystem()));
      assertTrue(
          it.getDescription().length() > comment.length() && it.getDescription().contains(comment));
    });
  }

  @Test
  void bulkDeleteAttributes() throws Exception {
    BulkInfoUpdateRQ request = new BulkInfoUpdateRQ();
    List<Long> launchIds = Arrays.asList(1L, 2L, 3L);
    request.setIds(launchIds);
    BulkInfoUpdateRQ.Description description = new BulkInfoUpdateRQ.Description();
    description.setAction(BulkInfoUpdateRQ.Action.CREATE);
    String comment = "created";
    description.setComment(comment);
    request.setDescription(description);
    UpdateItemAttributeRQ updateItemAttributeRQ = new UpdateItemAttributeRQ();
    updateItemAttributeRQ.setAction(BulkInfoUpdateRQ.Action.DELETE);
    updateItemAttributeRQ.setFrom(new AttributeResource("testKey", "testValue"));
    request.setAttributes(Lists.newArrayList(updateItemAttributeRQ));

    mockMvc.perform(
            put(DEFAULT_PROJECT_BASE_URL + "/item/info").with(token(oAuthHelper.getDefaultToken()))
                .contentType(APPLICATION_JSON).content(objectMapper.writeValueAsBytes(request)))
        .andExpect(status().isOk());

    List<TestItem> items = testItemRepository.findAllById(launchIds);
    items.forEach(it -> testItemRepository.refresh(it));

    items.forEach(it -> {
      assertTrue(it.getAttributes().stream().noneMatch(
          attr -> "testKey".equals(attr.getKey()) && attr.getValue().equals("testValue")
              && !attr.isSystem()));
      assertEquals(comment, it.getDescription());
    });
  }

  @Test
  void failValidationOnbulkUpdate() throws Exception {
    BulkInfoUpdateRQ request = new BulkInfoUpdateRQ();
    List<Long> launchIds = Arrays.asList(4L, 5L);
    request.setIds(launchIds);
    BulkInfoUpdateRQ.Description description = new BulkInfoUpdateRQ.Description();
    description.setAction(BulkInfoUpdateRQ.Action.UPDATE);
    String comment = "updated";
    description.setComment(comment);
    request.setDescription(description);
    UpdateItemAttributeRQ updateItemAttributeRQ = new UpdateItemAttributeRQ();
    updateItemAttributeRQ.setAction(BulkInfoUpdateRQ.Action.CREATE);
    updateItemAttributeRQ.setTo(new AttributeResource("createdKey", "createdValue"));
    request.setAttributes(Lists.newArrayList(updateItemAttributeRQ));

    mockMvc.perform(
            put(DEFAULT_PROJECT_BASE_URL + "/item/info").with(token(oAuthHelper.getDefaultToken()))
                .contentType(APPLICATION_JSON).content(objectMapper.writeValueAsBytes(request)))
        .andExpect(status().isForbidden());
  }
}
