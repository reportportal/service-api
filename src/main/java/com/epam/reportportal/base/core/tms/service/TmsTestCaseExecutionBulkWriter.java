package com.epam.reportportal.base.core.tms.service;

import com.epam.reportportal.base.core.item.identity.IdentityUtil;
import com.epam.reportportal.base.core.item.identity.TestCaseHashGenerator;
import com.epam.reportportal.base.core.tms.dto.TmsStepsManualScenarioRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRS;
import com.epam.reportportal.base.core.tms.dto.TmsTextManualScenarioRS;
import com.epam.reportportal.base.core.tms.mapper.SuiteTestItemBuilder;
import com.epam.reportportal.base.core.tms.mapper.TestCaseItemBuilder;
import com.epam.reportportal.base.core.tms.mapper.TmsManualScenarioMapper;
import com.epam.reportportal.base.core.tms.mapper.TmsTestCaseExecutionMapper;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseExecutionBulkRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseExecutionBulkRepository.Folder;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseExecutionBulkRepository.Step;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseExecution;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Builds one partition with the single-case mappers, without attaching the new items to Hibernate. */
@Service
@RequiredArgsConstructor
public class TmsTestCaseExecutionBulkWriter {

  private final TmsTestCaseExecutionBulkRepository repository;
  private final SuiteTestItemBuilder suiteBuilder;
  private final TestCaseItemBuilder caseBuilder;
  private final TestCaseHashGenerator hashGenerator;
  private final TmsTestCaseExecutionMapper executionMapper;
  private final TmsManualScenarioMapper scenarioMapper;
  private final NestedStepsService nestedSteps;

  /** Writes the validated cases and their folder hierarchy within the caller's launch transaction. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void write(long projectId, Launch launch, List<TmsTestCaseRS> cases) {
    var folderIds = cases.stream().map(tc -> tc.getTestFolder().getId()).distinct().toList();
    var folders = repository.findFolders(projectId, launch.getId(), folderIds);
    var suites = new HashMap<Long, TestItem>();
    var names = new HashMap<Long, String>();
    var markHavingChildren = new ArrayList<Long>();
    for (var folder : folders.values()) {
      var suite = folder.existingSuite();
      if (suite != null) {
        suites.put(folder.source().getId(), suite);
        names.put(suite.getItemId(), suite.getName());
      }
    }

    var missing = missingParentsFirst(folderIds, folders, suites, markHavingChildren);
    var ids = repository.nextItemIds(missing.size() + cases.size()).iterator();
    var newSuites = new LinkedHashMap<Long, TestItem>();
    for (var folder : missing.values()) {
      var source = folder.source();
      var parent = suites.get(folder.parentId());
      var suite = suiteBuilder.buildSuiteItem(source, launch, source.getId());
      suite.setHasChildren(true);
      suite.setParentId(parent == null ? null : parent.getItemId());
      identify(suite, parent, ids.next(), projectId, names);
      suites.put(source.getId(), suite);
      newSuites.put(source.getId(), suite);
      names.put(suite.getItemId(), suite.getName());
    }

    var items = new ArrayList<>(newSuites.values());
    var executions = new ArrayList<TmsTestCaseExecution>(cases.size());
    var steps = new ArrayList<Step>();
    for (var tc : cases) {
      var suite = suites.get(tc.getTestFolder().getId());
      var item = caseBuilder.buildTestCaseItem(tc, suite, launch);
      identify(item, suite, ids.next(), projectId, names);
      items.add(item);
      executions.add(executionMapper.createTestCaseExecution(tc, launch, item, tc.getDefaultVersionId()));
      addSteps(tc, item, launch, steps);
    }
    if (!steps.isEmpty()) {
      assignStepPaths(steps, items);
    }
    repository.markHavingChildren(markHavingChildren);
    repository.insertItems(launch.getId(), items);
    repository.insertFolderLinks(launch.getId(), newSuites);
    repository.insertExecutions(launch.getId(), executions, steps);
  }

  // An existing suite retains its original launch path even if the library folder has moved.
  private Map<Long, Folder> missingParentsFirst(List<Long> folderIds, Map<Long, Folder> folders,
      Map<Long, TestItem> suites, List<Long> markHavingChildren) {
    var missing = new LinkedHashMap<Long, Folder>();
    for (var id : folderIds) {
      var chain = new ArrayList<Folder>();
      var visited = new HashSet<Long>();
      while (id != null && !missing.containsKey(id) && visited.add(id)) {
        var folder = folders.get(id);
        if (folder == null) {
          throw new IllegalStateException("Missing test folder in project: " + id);
        }
        var existing = suites.get(id);
        if (existing != null) {
          if (!existing.isHasChildren()) {
            markHavingChildren.add(existing.getItemId());
            existing.setHasChildren(true);
          }
          break;
        }
        chain.add(folder);
        id = folder.parentId();
      }
      for (var folder : chain.reversed()) {
        missing.put(folder.source().getId(), folder);
      }
    }
    return missing;
  }

  private void identify(TestItem item, TestItem parent, Long id, long projectId, Map<Long, String> names) {
    item.setItemId(id);
    item.setPath(parent == null ? id.toString() : parent.getPath() + "." + id);
    item.setTestCaseHash(hashGenerator.generate(item,
        parent == null ? List.of() : IdentityUtil.getItemTreeIds(parent), projectId, names));
  }

  private void addSteps(TmsTestCaseRS tc, TestItem parent, Launch launch, List<Step> steps) {
    var scenario = tc.getManualScenario();
    if (!scenarioMapper.isValidScenario(scenario)) {
      return;
    }
    if (scenario instanceof TmsStepsManualScenarioRS multi) {
      for (var i = 0; i < multi.getSteps().size(); i++) {
        var source = multi.getSteps().get(i);
        steps.add(new Step(nestedSteps.buildNestedStep(source, parent, launch, i), source.getId()));
      }
    } else if (scenario instanceof TmsTextManualScenarioRS text) {
      steps.add(new Step(nestedSteps.buildNestedStep(text, parent, launch), null));
    }
  }

  private void assignStepPaths(List<Step> steps, List<TestItem> items) {
    var paths = new HashMap<Long, String>();
    items.forEach(item -> paths.put(item.getItemId(), item.getPath()));
    var ids = repository.nextItemIds(steps.size()).iterator();
    for (var step : steps) {
      var item = step.item();
      item.setItemId(ids.next());
      item.setPath(paths.get(item.getParentId()) + "." + item.getItemId());
      items.add(item);
    }
  }
}
