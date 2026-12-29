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

import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_FOLDER;

import com.epam.reportportal.base.core.tms.dto.TmsManualScenarioPreconditionsRQ;
import com.epam.reportportal.base.core.tms.dto.TmsManualScenarioType;
import com.epam.reportportal.base.core.tms.dto.TmsStepRQ;
import com.epam.reportportal.base.core.tms.dto.TmsStepsManualScenarioRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseAttributeRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderRQ;
import com.epam.reportportal.base.core.tms.service.TmsAttributeService;
import com.epam.reportportal.base.core.tms.service.TmsTestCaseService;
import com.epam.reportportal.base.core.tms.service.TmsTestFolderService;
import com.epam.reportportal.base.demodata.world.model.DemoAttribute;
import com.epam.reportportal.base.demodata.world.model.DemoTms;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCase;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jooq.Record2;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes the TMS library of a demo pack (attribute dictionary, folders, cases with steps and attributes) through the
 * TMS services, before the launches: the display ids the server gives the cases replace the {@code ${case:KEY}}
 * placeholders of the launches ({@link TmsLibrary#displayIdOf()}).
 *
 * <ul>
 *   <li>A top-level folder with a pack name is reused when its description starts with the folder marker of
 *   {@code org.json}; any other one with that name fails the call with 409 before anything is written.</li>
 *   <li>A case is identified by its external id ({@code demo:<key>}); a case the project already has is reused as it
 *   is.</li>
 * </ul>
 * Milestones, plans and runs are written by a later writer.
 */
@Service
@RequiredArgsConstructor
public class DemoWorldTmsLibraryWriter {

  private final DemoWorldReader reader;
  private final TmsAttributeService attributeService;
  private final TmsTestFolderService folderService;
  private final TmsTestCaseService caseService;
  private final TmsTestCaseRepository caseRepository;
  private final DSLContext dsl;

  /**
   * @param tms        the pack's TMS data
   * @param user       the author
   * @param membership the target project
   * @return folder and case ids, and the display id of every case key
   */
  @Transactional
  public TmsLibrary write(DemoTms tms, ReportPortalUser user, MembershipDetails membership) {
    long projectId = membership.getProjectId();
    Map<String, Long> folderIds = existingFolders(tms, projectId);
    for (DemoTms.Folder folder : tms.folders()) {
      if (!folderIds.containsKey(folder.ref())) {
        TmsTestFolderRQ rq = TmsTestFolderRQ.builder().name(folder.name()).description(folder.description()).build();
        folderIds.put(folder.ref(), folderService.create(projectId, rq).getId());
      }
    }
    Map<String, Long> attributeIds = new HashMap<>();
    for (DemoAttribute attribute : tms.attributes()) {
      attributeIds.put(attributeKey(attribute), attribute.value() == null
          ? attributeService.findOrCreateTag(projectId, attribute.key()).getId()
          : attributeService.findOrCreateAttribute(projectId, attribute.key(), attribute.value()).getId());
    }
    Map<String, Long> caseIds = new LinkedHashMap<>();
    Map<String, String> displayIds = new LinkedHashMap<>();
    for (DemoTms.Case testCase : tms.cases()) {
      String key = key(testCase.ref());
      TmsTestCase existing = caseRepository.findByProjectIdAndExternalId(projectId, testCase.externalId())
          .orElse(null);
      if (existing != null) {
        caseIds.put(key, existing.getId());
        displayIds.put(key, existing.getDisplayId());
        continue;
      }
      TmsTestCaseRS created = caseService.create(membership, user,
          caseRq(testCase, folderIds.get(testCase.folder()), attributeIds, projectId));
      caseIds.put(key, created.getId());
      displayIds.put(key, created.getDisplayId());
    }
    return new TmsLibrary(Map.copyOf(folderIds), Map.copyOf(caseIds), Map.copyOf(displayIds));
  }

  /**
   * The pre-check of {@link #write}, for a caller that checks everything before its first write.
   *
   * @param tms       the pack's TMS data
   * @param projectId the target project
   * @throws ReportPortalException 409 on a name clash with an unmarked top-level folder
   */
  void checkFolders(DemoTms tms, long projectId) {
    existingFolders(tms, projectId);
  }

  /**
   * Top-level folders with a pack name: a marked one is reused, any other one refuses the write.
   */
  private Map<String, Long> existingFolders(DemoTms tms, long projectId) {
    String marker = reader.org().markers().folderDescriptionPrefix();
    Map<String, Long> result = new HashMap<>();
    for (DemoTms.Folder folder : tms.folders()) {
      Record2<Long, String> existing = dsl.select(TMS_TEST_FOLDER.ID, TMS_TEST_FOLDER.DESCRIPTION)
          .from(TMS_TEST_FOLDER)
          .where(TMS_TEST_FOLDER.PROJECT_ID.eq(projectId).and(TMS_TEST_FOLDER.PARENT_ID.isNull())
              .and(TMS_TEST_FOLDER.NAME.eq(folder.name())))
          .fetchAny();
      if (existing == null) {
        continue;
      }
      if (existing.value2() == null || !existing.value2().startsWith(marker)) {
        throw new ReportPortalException(ErrorType.DEMO_DATA_CONFLICT, "The test library already has a folder named '"
            + folder.name() + "' that is not part of the demo data. Rename or delete it to generate the demo data.");
      }
      result.put(folder.ref(), existing.value1());
    }
    return result;
  }

  private static TmsTestCaseRQ caseRq(DemoTms.Case testCase, Long folderId, Map<String, Long> attributeIds,
      long projectId) {
    List<TmsTestCaseAttributeRQ> attributes = testCase.attributes().stream().map(a -> {
      Long id = attributeIds.get(attributeKey(a));
      if (id == null) {
        throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
            "Attribute " + attributeKey(a) + " of " + testCase.ref() + " is not in the dictionary of project "
                + projectId);
      }
      return TmsTestCaseAttributeRQ.builder().id(id).build();
    }).toList();
    TmsStepsManualScenarioRQ scenario = TmsStepsManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.STEPS)
        .executionEstimationTime(testCase.estimateMinutes() == null ? JsonNullable.undefined()
            : JsonNullable.of(testCase.estimateMinutes()))
        .preconditions(TmsManualScenarioPreconditionsRQ.builder().value(testCase.preconditions()).build())
        .steps(testCase.steps().stream().map(s -> TmsStepRQ.builder().instructions(s.instructions())
            .expectedResult(s.expectedResult()).build()).toList())
        .build();
    return TmsTestCaseRQ.builder()
        .name(testCase.name())
        .description(testCase.description())
        .priority(testCase.priority())
        .externalId(testCase.externalId())
        .testFolderId(folderId)
        .attributes(attributes)
        .manualScenario(scenario)
        .build();
  }

  private static String attributeKey(DemoAttribute attribute) {
    return attribute.key() + "|" + attribute.value();
  }

  /**
   * @param ref {@code case:<key>}
   * @return the key
   */
  static String key(String ref) {
    return ref.substring(ref.indexOf(':') + 1);
  }

  /**
   * The written library.
   *
   * @param folderIds  folder ref to id
   * @param caseIds    case key to id
   * @param displayIds case key to the display id the server gave it
   */
  public record TmsLibrary(Map<String, Long> folderIds, Map<String, Long> caseIds, Map<String, String> displayIds) {

    /**
     * @return case key to its display id, the key itself for a case outside the library
     */
    public UnaryOperator<String> displayIdOf() {
      return key -> displayIds.getOrDefault(key, key);
    }
  }
}
