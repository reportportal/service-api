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
import com.epam.reportportal.base.core.tms.dto.CreateTmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.CreateTmsTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.TmsMilestoneCreateRQ;
import com.epam.reportportal.base.core.tms.dto.TmsMilestonePatchRQ;
import com.epam.reportportal.base.core.tms.dto.TmsMilestoneRS;
import com.epam.reportportal.base.core.tms.dto.TmsMilestoneStatus;
import com.epam.reportportal.base.core.tms.dto.TmsMilestoneType;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionCommentAttachmentRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionCommentRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestPlanAttributeRQ;
import com.epam.reportportal.base.core.tms.service.TmsAttachmentService;
import com.epam.reportportal.base.core.tms.service.TmsManualLaunchService;
import com.epam.reportportal.base.core.tms.service.TmsMilestoneService;
import com.epam.reportportal.base.core.tms.service.TmsTestCaseExecutionService;
import com.epam.reportportal.base.core.tms.service.TmsTestPlanService;
import com.epam.reportportal.base.demodata.world.DemoWorldTmsLibraryWriter.TmsLibrary;
import com.epam.reportportal.base.demodata.world.model.DemoTicket;
import com.epam.reportportal.base.demodata.world.model.DemoTms;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseExecution;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.issue.DefineIssueRQ;
import com.epam.reportportal.base.model.issue.IssueDefinition;
import com.epam.reportportal.base.reporting.Issue;
import com.epam.reportportal.base.reporting.ItemAttributesRQ;
import com.epam.reportportal.base.reporting.Mode;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes the TMS calendar and runs of a demo pack through the TMS services, after the library:
 * <ol>
 *   <li>milestones, dated from day zero ({@link DemoClock#day(int)}), automatic status off;</li>
 *   <li>test plans in their milestone, with their cases (automated ones included);</li>
 *   <li>runs: one manual launch per run, started at the run's start in either form
 *   ({@link DemoClock#runStart}), with the marker uuid {@code demo_uuid(project, "manual", name, T0)} like the kit;
 *   the results are written through the execution patch, with their comments and screenshots (uploaded through
 *   {@link TmsAttachmentService} and attached to the execution comment); a result's ticket is linked through
 *   the defect update ({@link UpdateTestItemHandler#defineTestItemsIssues}), never through the link endpoint.</li>
 * </ol>
 * The TMS services stamp the run's items and their finish with "now" (EPMRPP-124787: {@code TestCaseItemBuilder},
 * {@code SuiteTestItemBuilder}, {@code NestedStepItemBuilder} and the finish in
 * {@code TmsTestCaseExecutionServiceImpl}). Each run is therefore written in one transaction that ends by moving those
 * times by the same amount, so that the run's items start at the run's start and keep their order and durations.
 */
@Service
@RequiredArgsConstructor
public class DemoWorldTmsRunWriter {

  private static final String TO_INVESTIGATE = "ti001";

  private final TmsMilestoneService milestoneService;
  private final TmsTestPlanService planService;
  private final TmsManualLaunchService manualLaunchService;
  private final TmsTestCaseExecutionService executionService;
  private final TmsAttachmentService attachmentService;
  private final DemoWorldReader reader;
  private final UpdateTestItemHandler updateTestItemHandler;
  private final LaunchRepository launchRepository;
  private final DSLContext dsl;

  /**
   * Writes the milestones and the plans with their cases.
   *
   * @param tms        the pack's TMS data
   * @param library    the written library
   * @param clock      T0 of this generation
   * @param membership the target project
   * @return milestone and plan ids by ref
   */
  @Transactional
  public TmsCalendar writePlans(DemoTms tms, TmsLibrary library, DemoClock clock, MembershipDetails membership) {
    long projectId = membership.getProjectId();
    Map<String, Long> milestones = new LinkedHashMap<>();
    for (DemoTms.Milestone milestone : tms.milestones()) {
      TmsMilestoneStatus status = TmsMilestoneStatus.valueOf(milestone.status());
      TmsMilestoneRS created = milestoneService.create(projectId, TmsMilestoneCreateRQ.builder()
          .name(milestone.name())
          .type(TmsMilestoneType.valueOf(milestone.type()))
          .status(status)
          .startDate(clock.day(milestone.startDayOffset()))
          .endDate(clock.day(milestone.endDayOffset()))
          .autoStartOnStartDate(milestone.autoStatus())
          .autoStartOnFirstExecution(milestone.autoStatus())
          .autoCompleteAfterDeadline(milestone.autoStatus())
          .build());
      if (created.getStatus() != status) {
        milestoneService.patch(projectId, created.getId(), TmsMilestonePatchRQ.builder().status(status).build());
      }
      milestones.put(milestone.ref(), created.getId());
    }
    Map<String, Long> plans = new LinkedHashMap<>();
    for (DemoTms.Plan plan : tms.plans()) {
      CreateTmsTestPlanRQ rq = new CreateTmsTestPlanRQ();
      rq.setName(plan.name());
      rq.setDescription(plan.description());
      rq.setMilestoneId(milestones.get(plan.milestone()));
      rq.setAttributes(plan.attributes().stream().map(a -> {
        TmsTestPlanAttributeRQ attribute = new TmsTestPlanAttributeRQ();
        attribute.setKey(a.key());
        attribute.setValue(a.value());
        return attribute;
      }).toList());
      rq.setTestCaseIds(plan.cases().stream().map(c -> caseId(library, c)).toList());
      plans.put(plan.ref(), planService.createWithTestCases(projectId, rq).getId());
    }
    return new TmsCalendar(Map.copyOf(milestones), Map.copyOf(plans));
  }

  /**
   * Writes one run with its results, then moves the times the TMS services stamped with "now".
   *
   * @param run the run
   * @param ctx what all runs of the pack share
   * @return id of the manual launch
   */
  @Transactional
  public Long writeRun(DemoTms.Run run, RunContext ctx) {
    DemoTms tms = ctx.tms();
    TmsLibrary library = ctx.library();
    DemoClock clock = ctx.clock();
    ReportPortalUser user = ctx.user();
    MembershipDetails membership = ctx.membership();
    long projectId = membership.getProjectId();
    Instant start = clock.runStart(run);
    Instant stampedFrom = Instant.now();
    String planName = tms.plans().stream().filter(p -> p.ref().equals(run.plan())).findFirst()
        .map(DemoTms.Plan::name).orElseThrow();
    Long launchId = manualLaunchService.create(projectId, user, CreateTmsManualLaunchRQ.builder()
        .name(run.name())
        .uuid(runUuid(run, clock, membership))
        .startTime(start.toString())
        .mode(Mode.DEFAULT)
        .description(description(run, planName))
        .testPlan(TmsManualLaunchTestPlanRQ.builder().id(ctx.calendar().planIds().get(run.plan())).build())
        .testCaseIds(run.cases().stream().map(c -> caseId(library, c)).toList())
        .attributes(run.attributes().stream().map(a -> new ItemAttributesRQ(a.key(), a.value(), a.isSystem()))
            .collect(Collectors.toList()))
        .build()).getId();
    Map<Long, TmsTestCaseExecution> executions = executionService.findByLaunchId(launchId).stream()
        .collect(Collectors.toMap(TmsTestCaseExecution::getTestCaseId, Function.identity(), (a, b) -> a));
    for (DemoTms.Result result : run.results()) {
      Long caseId = caseId(library, result.testCase());
      TmsTestCaseExecution execution = executions.get(caseId);
      if (execution == null) {
        throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
            "Run " + run.ref() + " has no execution for " + result.testCase());
      }
      TmsTestCaseExecutionRQ rq = TmsTestCaseExecutionRQ.builder().status(result.status()).build();
      rq.setExecutionComment(comment(result, library, projectId));
      TmsTestCaseExecutionRS patched = manualLaunchService.patchTestCaseExecution(membership, launchId,
          execution.getId(), rq, user);
      if (result.ticket() != null) {
        linkTicket(patched.getTestItemId(), ctx.tickets().get(result.ticket()), result, user, membership);
      }
    }
    rebase(launchId, stampedFrom, start);
    return launchId;
  }

  /**
   * The result's comment and screenshot, or {@code null} when it has neither (an empty comment is no comment).
   */
  private TmsTestCaseExecutionCommentRQ comment(DemoTms.Result result, TmsLibrary library, long projectId) {
    String text = result.comment() == null || result.comment().isEmpty() ? null
        : DemoCasePlaceholders.replace(result.comment(), library.displayIdOf());
    if (text == null && result.screenshot() == null) {
      return null;
    }
    List<TmsTestCaseExecutionCommentAttachmentRQ> attachments = result.screenshot() == null ? null
        : List.of(new TmsTestCaseExecutionCommentAttachmentRQ(
            String.valueOf(attachmentService.uploadAttachment(projectId, screenshot(result.screenshot())).getId())));
    return TmsTestCaseExecutionCommentRQ.builder().comment(text).attachments(attachments).build();
  }

  private MockMultipartFile screenshot(String path) {
    String name = DemoWorldLogWriter.fileName(path);
    String contentType = MediaTypeFactory.getMediaType(name).orElse(MediaType.APPLICATION_OCTET_STREAM).toString();
    try (InputStream in = reader.resource(path).getInputStream()) {
      return new MockMultipartFile(name, name, contentType, in.readAllBytes());
    } catch (IOException e) {
      throw new ReportPortalException("Unable to read demo screenshot " + path, e);
    }
  }

  /**
   * The kit's run uuid: {@code demo_uuid(project, "manual", name, int(T0))}.
   */
  static String runUuid(DemoTms.Run run, DemoClock clock, MembershipDetails membership) {
    return DemoUuids.demoUuid(membership.getProjectKey(), "manual", run.name(), clock.t0().getEpochSecond());
  }

  /**
   * The run's description from the export; older exports do not carry it, then the kit's two texts are used.
   */
  static String description(DemoTms.Run run, String planName) {
    if (run.description() != null) {
      return run.description();
    }
    if ("sync".equals(run.kind())) {
      return "Nightly automated results of build `" + run.build() + "` recorded in the plan *" + planName
          + "*: the same outcomes the nightly launches show. Demo data.";
    }
    return "Manual run of *" + planName + "* on build `" + run.build() + "`. Demo data.";
  }

  private void linkTicket(Long itemId, DemoTicket ticket, DemoTms.Result result, ReportPortalUser user,
      MembershipDetails membership) {
    if (ticket == null) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR, "Unknown demo ticket " + result.ticket());
    }
    Issue issue = new Issue();
    issue.setIssueType(TO_INVESTIGATE);
    issue.setAutoAnalyzed(false);
    issue.setIgnoreAnalyzer(false);
    issue.setExternalSystemIssues(Set.of(DemoWorldDecisionWriter.link(ticket)));
    IssueDefinition definition = new IssueDefinition();
    definition.setId(itemId);
    definition.setIssue(issue);
    DefineIssueRQ rq = new DefineIssueRQ();
    rq.setIssues(List.of(definition));
    updateTestItemHandler.defineTestItemsIssues(membership, rq, user);
  }

  /**
   * Moves the start and end times of the run's items, which the services stamped at or after {@code stampedFrom},
   * so that {@code stampedFrom} becomes the run's start. Every item of the launch was created in this transaction.
   */
  private void rebase(Long launchId, Instant stampedFrom, Instant start) {
    launchRepository.flush();
    long shiftMs = start.toEpochMilli() - stampedFrom.toEpochMilli();
    dsl.execute("UPDATE test_item SET start_time = start_time + (? * interval '1 millisecond') WHERE launch_id = ?",
        shiftMs, launchId);
    dsl.execute("UPDATE test_item_results r SET end_time = r.end_time + (? * interval '1 millisecond') "
        + "FROM test_item ti WHERE ti.item_id = r.result_id AND ti.launch_id = ? AND r.end_time IS NOT NULL",
        shiftMs, launchId);
  }

  private static Long caseId(TmsLibrary library, String caseRef) {
    Long id = library.caseIds().get(DemoWorldTmsLibraryWriter.key(caseRef));
    if (id == null) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR, "Case " + caseRef + " is not in the library");
    }
    return id;
  }

  /**
   * What all runs of one pack write share.
   *
   * @param tms        the pack's TMS data, for plan names
   * @param library    the written library
   * @param calendar   the written milestones and plans
   * @param tickets    ticket key to the ticket of the registry
   * @param clock      T0 of this generation
   * @param user       the user the runs are made by
   * @param membership the target project
   */
  public record RunContext(DemoTms tms, TmsLibrary library, TmsCalendar calendar, Map<String, DemoTicket> tickets,
                           DemoClock clock, ReportPortalUser user, MembershipDetails membership) {

  }

  /**
   * Milestones and plans the writer created.
   *
   * @param milestoneIds milestone ref to id
   * @param planIds      plan ref to id
   */
  public record TmsCalendar(Map<String, Long> milestoneIds, Map<String, Long> planIds) {

  }
}
