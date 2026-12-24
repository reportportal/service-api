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

import com.epam.reportportal.base.core.item.FinishTestItemHandler;
import com.epam.reportportal.base.core.item.StartTestItemHandler;
import com.epam.reportportal.base.core.launch.attribute.LaunchAttributeHandlerService;
import com.epam.reportportal.base.demodata.world.model.DemoAttribute;
import com.epam.reportportal.base.demodata.world.model.DemoItem;
import com.epam.reportportal.base.demodata.world.model.DemoLaunchFile;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.TestItemIssueGroup;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.FinishTestItemRQ;
import com.epam.reportportal.base.reporting.Issue;
import com.epam.reportportal.base.reporting.ItemAttributesRQ;
import com.epam.reportportal.base.reporting.Mode;
import com.epam.reportportal.base.reporting.StartLaunchRQ;
import com.epam.reportportal.base.reporting.StartTestItemRQ;
import com.epam.reportportal.base.ws.converter.builders.LaunchBuilder;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes one launch file of the demo world into a project, backdated to {@code T0 + offset}:
 * <ol>
 *   <li>the launch, through the repository like the legacy demo generator, with the marker uuid
 *   {@link DemoUuids#launchUuid(String, String, String)};</li>
 *   <li>the items in file order (parents first, nested steps under their step, retries with {@code retryOf}),
 *   through {@link StartTestItemHandler}, with the logs and attached files of each item
 *   ({@link DemoWorldLogWriter});</li>
 *   <li>the items finished in reverse order through {@link FinishTestItemHandler}: steps with their status, skipped
 *   steps as {@code NOT_ISSUE}, failed steps left To Investigate (the defect decisions are written later, once);</li>
 *   <li>the launch finished with its status computed from the root items.</li>
 * </ol>
 * No {@code LaunchFinishedEvent} is published, so neither auto-analysis, unique-error analysis nor notifications run
 * on the generated launch. One transaction per launch.
 */
@Service
@RequiredArgsConstructor
public class DemoWorldLaunchWriter {

  private final LaunchRepository launchRepository;
  private final LaunchAttributeHandlerService launchAttributeHandlerService;
  private final StartTestItemHandler startTestItemHandler;
  private final FinishTestItemHandler finishTestItemHandler;
  private final TestItemRepository testItemRepository;
  private final DemoWorldLogWriter logWriter;

  /**
   * @param file       the launch file
   * @param clock      T0 of this generation
   * @param caseIds    case key to the text that replaces its {@code ${case:KEY}} placeholder
   * @param user       the owner of the launch
   * @param membership the target project, with the projectKey the marker uuid is derived from
   * @return the written launch with the uuids of its items
   */
  @Transactional
  public WrittenLaunch write(DemoLaunchFile file, DemoClock clock, Function<String, String> caseIds,
      ReportPortalUser user, MembershipDetails membership) {
    Launch launch = startLaunch(file, clock, caseIds, user, membership);
    Map<String, String> uuids = new HashMap<>();
    DemoWorldLogWriter.Batch logs = logWriter.batch(launch, clock, caseIds);
    for (DemoItem item : file.items()) {
      StartTestItemRQ rq = startItemRq(item, launch.getUuid(), clock, caseIds, uuids);
      String uuid = item.parent() == null
          ? startTestItemHandler.startRootItem(user, membership, rq).getId()
          : startTestItemHandler.startChildItem(user, membership, rq, uuids.get(item.parent())).getId();
      uuids.put(item.ref(), uuid);
      if (item.logs() != null && !item.logs().isEmpty()) {
        logs.add(testItemRepository.findByUuid(uuid)
            .orElseThrow(() -> new ReportPortalException(ErrorType.TEST_ITEM_NOT_FOUND, uuid)), item.logs());
      }
    }
    logs.flush();
    List<DemoItem> items = file.items();
    for (int i = items.size() - 1; i >= 0; i--) {
      DemoItem item = items.get(i);
      finishTestItemHandler.finishTestItem(user, membership, uuids.get(item.ref()),
          finishItemRq(item, launch.getUuid(), clock));
    }
    finishLaunch(launch, file, clock);
    return new WrittenLaunch(launch.getId(), launch.getUuid(), Map.copyOf(uuids));
  }

  /**
   * A launch the writer has committed.
   *
   * @param id        launch id
   * @param uuid      launch uuid (the marker uuid)
   * @param itemUuids item ref of the launch file to the uuid of the written item
   */
  public record WrittenLaunch(Long id, String uuid, Map<String, String> itemUuids) {

  }

  /**
   * @param file       the launch file
   * @param membership the target project
   * @return the marker uuid the launch gets in that project
   */
  public static String launchUuid(DemoLaunchFile file, MembershipDetails membership) {
    return DemoUuids.launchUuid(membership.getProjectKey(), file.name(), file.build());
  }

  private Launch startLaunch(DemoLaunchFile file, DemoClock clock, Function<String, String> caseIds,
      ReportPortalUser user, MembershipDetails membership) {
    StartLaunchRQ rq = new StartLaunchRQ();
    rq.setName(file.name());
    rq.setUuid(launchUuid(file, membership));
    rq.setMode(Mode.valueOf(file.mode()));
    rq.setDescription(DemoCasePlaceholders.replace(file.description(), caseIds));
    rq.setStartTime(clock.at(file.startOffsetMs()));
    Launch launch = new LaunchBuilder().addStartRQ(rq).addAttributes(attributes(file.attributes(), caseIds))
        .addProject(membership.getProjectId()).get();
    launchAttributeHandlerService.handleLaunchStart(launch);
    launch.setUserId(user.getUserId());
    launchRepository.save(launch);
    launchRepository.refresh(launch);
    return launch;
  }

  private void finishLaunch(Launch launch, DemoLaunchFile file, DemoClock clock) {
    boolean failed = launchRepository.hasRootItemsWithStatusNotEqual(launch.getId(), StatusEnum.PASSED.name(),
        StatusEnum.INFO.name(), StatusEnum.WARN.name());
    launch.setStatus(failed ? StatusEnum.FAILED : StatusEnum.PASSED);
    launch.setEndTime(clock.at(file.endOffsetMs()));
    launchAttributeHandlerService.handleLaunchFinish(launch);
    launchRepository.save(launch);
  }

  private static StartTestItemRQ startItemRq(DemoItem item, String launchUuid, DemoClock clock,
      Function<String, String> caseIds, Map<String, String> uuids) {
    StartTestItemRQ rq = new StartTestItemRQ();
    rq.setLaunchUuid(launchUuid);
    rq.setName(DemoCasePlaceholders.replace(item.name(), caseIds));
    rq.setType(item.type());
    rq.setStartTime(clock.at(item.startOffsetMs()));
    rq.setHasStats(item.hasStats());
    rq.setDescription(DemoCasePlaceholders.replace(item.description(), caseIds));
    rq.setCodeRef(item.codeRef());
    rq.setTestCaseId(item.testCaseId());
    if (item.attributes() != null && !item.attributes().isEmpty()) {
      rq.setAttributes(attributes(item.attributes(), caseIds));
    }
    if (item.retry()) {
      rq.setRetry(true);
    }
    if (item.retryOf() != null) {
      rq.setRetryOf(uuids.get(item.retryOf()));
    }
    return rq;
  }

  private static FinishTestItemRQ finishItemRq(DemoItem item, String launchUuid, DemoClock clock) {
    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setLaunchUuid(launchUuid);
    rq.setEndTime(clock.at(item.endOffsetMs()));
    if (item.status() != null) {
      StatusEnum status = StatusEnum.fromValue(item.status()).orElseThrow(
          () -> new IllegalArgumentException("Unknown status " + item.status() + " of item " + item.ref()));
      rq.setStatus(status.name());
      if (status == StatusEnum.SKIPPED) {
        Issue issue = new Issue();
        issue.setIssueType(TestItemIssueGroup.NOT_ISSUE_FLAG.getValue());
        rq.setIssue(issue);
      }
    }
    return rq;
  }

  private static Set<ItemAttributesRQ> attributes(List<DemoAttribute> attributes, Function<String, String> caseIds) {
    if (attributes == null) {
      return new LinkedHashSet<>();
    }
    return attributes.stream()
        .map(a -> new ItemAttributesRQ(a.key(), DemoCasePlaceholders.replace(a.value(), caseIds), a.isSystem()))
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }
}
