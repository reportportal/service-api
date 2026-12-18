package com.epam.reportportal.base.core.tms.mapper;

import com.epam.reportportal.base.core.tms.TmsTestCasePriority;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseImportRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionInTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionLaunchRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseInTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseMetricsRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchPatchTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchPatchTestCasesRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationError;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationResultRS;
import com.epam.reportportal.base.core.tms.mapper.config.CommonMapperConfig;
import com.epam.reportportal.base.core.tms.service.TmsDisplayIdService;
import com.epam.reportportal.base.core.tms.sync.dto.RemoteTestCase;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCase;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseExecution;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseVersion;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestFolder;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.Named;
import org.mapstruct.NullValueCheckStrategy;
import org.mapstruct.NullValuePropertyMappingStrategy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

@Mapper(config = CommonMapperConfig.class, uses = {
    TmsTestCaseAttributeMapper.class
})
public abstract class TmsTestCaseMapper implements DtoMapper<TmsTestCase, TmsTestCaseRS> {

  @Autowired
  protected TmsManualScenarioMapper tmsManualScenarioMapper;

  @Autowired
  protected TmsDisplayIdService tmsDisplayIdService;

  @Mapping(target = "manualScenario",
      expression = "java(tmsManualScenarioMapper.convert(defaultCaseVersion.getManualScenario()))")
  @Mapping(target = "id", source = "tmsTestCase.id")
  @Mapping(target = "name", source = "tmsTestCase.name")
  @Mapping(target = "priority", source = "tmsTestCase.priority")
  @Mapping(target = "displayId", source = "tmsTestCase.displayId")
  @Mapping(target = "defaultVersionId", source = "defaultCaseVersion.id")
  @Mapping(target = "origin", source = "tmsTestCase.origin")
  @Mapping(target = "status", source = "tmsTestCase.status")
  @Mapping(target = "updatedAt", source = "tmsTestCase.updatedAt")
  @Mapping(target = "metrics", source = "metrics")
  public abstract TmsTestCaseRS convert(
      TmsTestCase tmsTestCase,
      TmsTestCaseVersion defaultCaseVersion,
      TmsTestCaseMetricsRS metrics
  );

  @Mapping(target = "manualScenario",
      expression = "java(tmsManualScenarioMapper.convert(defaultCaseVersion.getManualScenario()))")
  @Mapping(target = "id", source = "tmsTestCase.id")
  @Mapping(target = "name", source = "tmsTestCase.name")
  @Mapping(target = "priority", source = "tmsTestCase.priority")
  @Mapping(target = "displayId", source = "tmsTestCase.displayId")
  @Mapping(target = "defaultVersionId", source = "defaultCaseVersion.id")
  @Mapping(target = "lastExecutionAt", source = "lastTestCaseExecution.testItem.startTime")
  @Mapping(target = "origin", source = "tmsTestCase.origin")
  @Mapping(target = "status", source = "tmsTestCase.status")
  @Mapping(target = "updatedAt", source = "tmsTestCase.updatedAt")
  @Mapping(target = "metrics", source = "metrics")
  public abstract TmsTestCaseRS convert(
      TmsTestCase tmsTestCase,
      TmsTestCaseVersion defaultCaseVersion,
      TmsTestCaseExecution lastTestCaseExecution,
      TmsTestCaseMetricsRS metrics
  );

  public Page<TmsTestCaseRS> convert(
      Collection<TmsTestCase> testCases,
      Map<Long, TmsTestCaseVersion> testCaseDefaultVersions,
      Map<Long, TmsTestCaseExecution> testCaseExecutions,
      Map<Long, TmsTestCaseMetricsRS> metricsByVersionId,
      Pageable pageable,
      long totalCount) {
    var tmsTestCaseRSList = testCases
        .stream()
        .map(testCase -> {
          var defaultVersion = testCaseDefaultVersions.get(testCase.getId());
          var metrics = defaultVersion == null ? null : metricsByVersionId.get(defaultVersion.getId());
          return convert(
              testCase,
              defaultVersion,
              testCaseExecutions.get(testCase.getId()),
              metrics);
        })
        .toList();
    return new PageImpl<>(
        tmsTestCaseRSList, pageable, totalCount
    );
  }

  @Mapping(target = "project.id", source = "projectId")
  @Mapping(target = "displayId", expression = "java(tmsDisplayIdService.generateTestCaseDisplayId(projectId))")
  @Mapping(target = "testFolder", expression = "java(convertToTmsTestFolder(testFolderId, projectId))")
  @Mapping(target = "attributes", ignore = true)
  @Mapping(target = "versions", ignore = true)
  @Mapping(target = "priority", expression = "java(normalizePriority(tmsTestCaseRQ.getPriority()))")
  @Mapping(target = "status", ignore = true) //defaults to READY (entity default); service overrides for AI-signalled creates
  public abstract TmsTestCase convertFromRQ(Long projectId, TmsTestCaseRQ tmsTestCaseRQ,
      Long testFolderId);

  @Mapping(target = "project.id", source = "projectId")
  @Mapping(target = "displayId", expression = "java(tmsDisplayIdService.generateTestCaseDisplayId(projectId))")
  @Mapping(target = "testFolder", expression = "java(convertToTmsTestFolder(testFolderId, projectId))")
  @Mapping(target = "attributes", ignore = true)
  @Mapping(target = "versions", ignore = true)
  @Mapping(target = "priority", expression = "java(normalizePriorityForPatch(tmsTestCaseRQ.getPriority()))")
  @Mapping(target = "status", expression = "java(patchStatus(tmsTestCaseRQ.getStatus()))")
  public abstract TmsTestCase convertFromPatchRQ(Long projectId, TmsTestCaseRQ tmsTestCaseRQ,
      Long testFolderId);

  @BeanMapping(nullValuePropertyMappingStrategy =
      NullValuePropertyMappingStrategy.SET_TO_NULL,
      nullValueCheckStrategy = NullValueCheckStrategy.ON_IMPLICIT_CONVERSION
  )
  @Mapping(target = "id", ignore = true)
  @Mapping(target = "displayId", ignore = true)
  @Mapping(target = "searchVector", ignore = true)
  @Mapping(target = "attributes", ignore = true)
  @Mapping(target = "dataset", ignore = true)
  @Mapping(target = "versions", ignore = true)
  @Mapping(target = "createdAt", ignore = true)
  @Mapping(target = "updatedAt", ignore = true)
  @Mapping(target = "position", ignore = true)
  @Mapping(target = "origin", ignore = true) //origin/status evolve only through dedicated flows, not blanket upsert
  @Mapping(target = "status", ignore = true)
  @Mapping(target = "readyByType", ignore = true) //set only by the Ready/Draft change, never by a blanket copy
  @Mapping(target = "readyByUserId", ignore = true)
  @Mapping(target = "readyAt", ignore = true)
  @Mapping(target = "modifiedByAgent", ignore = true) //set only when a fix round changes the case
  public abstract void update(@MappingTarget TmsTestCase targetTestCase, TmsTestCase tmsTestCase);

  @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE,
      nullValueCheckStrategy = NullValueCheckStrategy.ALWAYS)
  @Mapping(target = "id", ignore = true)
  @Mapping(target = "displayId", ignore = true)
  @Mapping(target = "searchVector", ignore = true)
  @Mapping(target = "attributes", ignore = true)
  @Mapping(target = "dataset", ignore = true)
  @Mapping(target = "versions", ignore = true)
  @Mapping(target = "createdAt", ignore = true)
  @Mapping(target = "updatedAt", ignore = true)
  @Mapping(target = "position", ignore = true)
  @Mapping(target = "origin", ignore = true) //never a request field; service ratchets MANUAL->AI on AI signal
  @Mapping(target = "readyByType", ignore = true) //set only by the Ready/Draft change, never by a blanket copy
  @Mapping(target = "readyByUserId", ignore = true)
  @Mapping(target = "readyAt", ignore = true)
  @Mapping(target = "modifiedByAgent", ignore = true) //a plain boolean: copying it would reset "Modified by agent"
  public abstract void patch(@MappingTarget TmsTestCase existingTestCase,
      TmsTestCase tmsTestCase);

  protected TmsTestFolder convertToTmsTestFolder(Long tmsTestFolderId,
      Long projectId) {  //TODO use tmsTestFolderMapper
    if (tmsTestFolderId == null) {
      return null;
    }
    var tmsTestFolder = new TmsTestFolder();

    var project = new Project();
    project.setId(projectId);
    tmsTestFolder.setId(tmsTestFolderId);
    tmsTestFolder.setProject(project); //TODO refactor that

    return tmsTestFolder;
  }

  @Mapping(target = "id", ignore = true)
  @Mapping(target = "searchVector", ignore = true)
  @Mapping(target = "attributes", ignore = true)
  @Mapping(target = "dataset", ignore = true)
  @Mapping(target = "testPlans", ignore = true)
  @Mapping(target = "versions", ignore = true)
  @Mapping(target = "externalId", ignore = true) //externalId is unique
  @Mapping(target = "displayId", expression = "java(tmsDisplayIdService.generateTestCaseDisplayId(originalTestCase.getProject().getId()))")
  @Mapping(target = "createdAt", ignore = true)
  @Mapping(target = "updatedAt", ignore = true)
  @Mapping(target = "position", ignore = true) // the newest test case: last in custom order
  //a duplicate is a fresh, human-initiated copy: starts MANUAL/READY (entity defaults) rather
  //than inheriting the original's AI marker/lifecycle status, which was earned by that content
  @Mapping(target = "origin", ignore = true)
  @Mapping(target = "status", ignore = true)
  @Mapping(target = "readyByType", ignore = true) //who made the original Ready says nothing about the copy
  @Mapping(target = "readyByUserId", ignore = true)
  @Mapping(target = "readyAt", ignore = true)
  @Mapping(target = "modifiedByAgent", ignore = true)
  @Mapping(target = "name", source = "originalTestCase.name")
  @Mapping(target = "priority", source = "originalTestCase.priority")
  @Mapping(target = "description", source = "originalTestCase.description")
  @Mapping(target = "testFolder", source = "targetFolder")
  @Mapping(target = "project", source = "originalTestCase.project")
  public abstract TmsTestCase duplicateTestCase(TmsTestCase originalTestCase,
      TmsTestFolder targetFolder);

  public BatchTestCaseOperationResultRS toBatchOperationResult(List<Long> successfulIds,
      List<BatchTestCaseOperationError> errors) {
    BatchTestCaseOperationResultRS result = new BatchTestCaseOperationResultRS();
    result.setSuccessCount(successfulIds.size());
    result.setFailureCount(errors.size());
    result.setTotalCount(successfulIds.size() + errors.size());
    result.setErrors(errors);
    result.setSuccessTestCaseIds(successfulIds);
    return result;
  }

  /**
   * Converts test case to TmsTestCaseInTestPlanRS with last execution only (for list endpoint).
   *
   * @param testCase      the test case entity
   * @param version       the test case version
   * @param lastExecution the last execution (can be null)
   * @return TmsTestCaseInTestPlanRS with lastExecution populated, executions is null
   */
  @Mapping(target = "id", source = "testCase.id")
  @Mapping(target = "name", source = "testCase.name")
  @Mapping(target = "description", source = "testCase.description")
  @Mapping(target = "priority", source = "testCase.priority")
  @Mapping(target = "displayId", source = "testCase.displayId")
  @Mapping(target = "externalId", source = "testCase.externalId")
  @Mapping(target = "createdAt", source = "testCase.createdAt", qualifiedByName = "instantToMillis")
  @Mapping(target = "updatedAt", source = "testCase.updatedAt", qualifiedByName = "instantToMillis")
  @Mapping(target = "testFolder", source = "testCase.testFolder")
  @Mapping(target = "manualScenario", expression = "java(tmsManualScenarioMapper.convert(version.getManualScenario()))")
  @Mapping(target = "attributes", source = "testCase.attributes")
  @Mapping(target = "lastExecution", expression = "java(toExecutionInTestPlanRS(lastExecution, launch))")
  @Mapping(target = "executions", ignore = true)
  public abstract TmsTestCaseInTestPlanRS convertToTestCaseInTestPlanRS(
      TmsTestCase testCase,
      TmsTestCaseVersion version,
      TmsTestCaseExecution lastExecution,
      Launch launch
  );

  /**
   * Converts test case to TmsTestCaseInTestPlanRS with full execution history (for single item
   * endpoint).
   *
   * @param testCase      the test case entity
   * @param version       the test case version
   * @param lastExecution the last execution (can be null)
   * @param allExecutions all executions list
   * @return TmsTestCaseInTestPlanRS with both lastExecution and executions populated
   */
  @Mapping(target = "id", source = "testCase.id")
  @Mapping(target = "name", source = "testCase.name")
  @Mapping(target = "description", source = "testCase.description")
  @Mapping(target = "priority", source = "testCase.priority")
  @Mapping(target = "displayId", source = "testCase.displayId")
  @Mapping(target = "externalId", source = "testCase.externalId")
  @Mapping(target = "createdAt", source = "testCase.createdAt", qualifiedByName = "instantToMillis")
  @Mapping(target = "updatedAt", source = "testCase.updatedAt", qualifiedByName = "instantToMillis")
  @Mapping(target = "testFolder", source = "testCase.testFolder")
  @Mapping(target = "manualScenario", expression = "java(tmsManualScenarioMapper.convert(version.getManualScenario()))")
  @Mapping(target = "attributes", source = "testCase.attributes")
  @Mapping(target = "lastExecution",
      expression = "java(toExecutionInTestPlanRS(lastExecution, lastExecution != null ? launches.get(lastExecution.getLaunchId()) : null))")
  @Mapping(target = "executions", expression = "java(executionsToSet(allExecutions, launches))")
  public abstract TmsTestCaseInTestPlanRS convertToTestCaseInTestPlanRS(
      TmsTestCase testCase,
      TmsTestCaseVersion version,
      TmsTestCaseExecution lastExecution,
      List<TmsTestCaseExecution> allExecutions,
      Map<Long, Launch> launches
  );

  /**
   * Converts TmsTestCaseExecution to TmsTestCaseExecutionInTestPlanRS.
   *
   * @param execution the execution entity
   * @return TmsTestCaseExecutionInTestPlanRS
   */
  @Mapping(target = "id", source = "execution.id")
  @Mapping(target = "launch", expression = "java(testItemToLaunchRS(launch))")
  @Mapping(target = "status", source = "execution.testItem.itemResults.status")
  @Mapping(target = "startedAt", source = "execution.testItem.startTime", qualifiedByName = "instantToMillis")
  @Mapping(target = "finishedAt", source = "execution.testItem.itemResults.endTime", qualifiedByName = "instantToMillis")
  @Mapping(target = "duration", source = "execution.testItem.itemResults.duration")
  public abstract TmsTestCaseExecutionInTestPlanRS toExecutionInTestPlanRS(
      TmsTestCaseExecution execution, Launch launch);

  /**
   * Converts Launch to TmsTestCaseExecutionLaunchRS
   *
   * @param launch the launch
   * @return TmsTestCaseExecutionLaunchRS
   */
  @Mapping(target = "id", source = "id")
  @Mapping(target = "name", source = "name")
  @Mapping(target = "number", source = "number")
  @Mapping(target = "quickLaunch", expression = "java(com.epam.reportportal.base.infrastructure."
      + "persistence.entity.tms.TmsQuickLaunch.isQuickLaunch(launch))")
  public abstract TmsTestCaseExecutionLaunchRS testItemToLaunchRS(
      Launch launch);

  @Mapping(target = "testFolderId", source = "testFolderId",
      nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE,
      nullValueCheckStrategy = NullValueCheckStrategy.ALWAYS)
  @Mapping(target = "testCaseIds", source = "patchRequest.testCaseIds",
      nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE,
      nullValueCheckStrategy = NullValueCheckStrategy.ALWAYS)
  @Mapping(target = "priority", expression = "java(normalizePriorityForPatch(patchRequest.getPriority()))")
  public abstract BatchPatchTestCasesRS toBatchPatchTestCasesRS(
      Long testFolderId, BatchPatchTestCasesRQ patchRequest
  );

  public TmsTestCase convertFromImportRQ(long projectId, TmsTestCaseImportRQ importRQ, Long folderId) {
    var project = new Project();
    project.setId(projectId);
    var testCase = new TmsTestCase();
    testCase.setProject(project);
    testCase.setName(importRQ.getName());
    testCase.setDescription(importRQ.getDescription());
    testCase.setPriority(normalizePriority(importRQ.getPriority()));
    testCase.setExternalId(importRQ.getExternalId());
    testCase.setDisplayId(tmsDisplayIdService.generateTestCaseDisplayId(projectId));

    if (folderId != null) {
      var folder = new TmsTestFolder();
      folder.setId(folderId);
      folder.setProject(project);
      testCase.setTestFolder(folder);
    }

    return testCase;
  }

  public TmsTestCase convertFromRemote(RemoteTestCase remoteTestCase, TmsTestCase existing, Long projectId, Long localFolderId) {
    TmsTestCase testCase = existing != null ? existing : new TmsTestCase();
    if (existing == null) {
      var project = new Project();
      project.setId(projectId);
      testCase.setProject(project);
      testCase.setExternalId(remoteTestCase.getId());
      testCase.setDisplayId(tmsDisplayIdService.generateTestCaseDisplayId(projectId));
    }

    testCase.setPriority(normalizePriority(remoteTestCase.getPriority()));
    testCase.setName(remoteTestCase.getName());
    testCase.setDescription(remoteTestCase.getDescription());
    testCase.setSourceUpdatedAt(remoteTestCase.getUpdatedAt());

    if (localFolderId != null) {
      if (testCase.getTestFolder() != null
          && !localFolderId.equals(testCase.getTestFolder().getId())) {
        testCase.setPosition(null); // moved to another folder: not ordered there yet
      }
      testCase.setTestFolder(convertToTmsTestFolder(localFolderId, projectId));
    }

    return testCase;
  }

  @Named("normalizePriority")
  protected String normalizePriority(String priority) {
    return TmsTestCasePriority.normalize(priority);
  }

  /**
   * The status a PATCH asks for, or null when the request does not mention one. Null matters: the entity starts as
   * READY, so a patch carrying that default would make any Draft case Ready on a change of name.
   * <p>
   * Example: {@code patchStatus(DRAFT)} is the entity's DRAFT; {@code patchStatus(null)} is {@code null}.
   */
  protected com.epam.reportportal.base.infrastructure.persistence.entity.tms.enums.TmsTestCaseStatus patchStatus(
      com.epam.reportportal.base.core.tms.dto.TmsTestCaseStatus requestedStatus) {
    return requestedStatus == null ? null
        : com.epam.reportportal.base.infrastructure.persistence.entity.tms.enums.TmsTestCaseStatus.valueOf(
            requestedStatus.name());
  }

  @Named("normalizePriorityForPatch")
  protected String normalizePriorityForPatch(String priority) {
    if (priority == null || priority.trim().isEmpty()) {
      return null;
    }
    return normalizePriority(priority);
  }

  /**
   * Converts Instant to milliseconds (epoch millis).
   *
   * @param instant the instant
   * @return epoch milliseconds or null
   */
  @Named("instantToMillis")
  protected Long instantToMillis(java.time.Instant instant) {
    return instant != null ? instant.toEpochMilli() : null;
  }

  protected Set<TmsTestCaseExecutionInTestPlanRS> executionsToSet(
      List<TmsTestCaseExecution> executions,
      Map<Long, Launch> launches) {
    if (executions == null) {
      return null;
    }
    return executions
        .stream()
        .map(execution -> toExecutionInTestPlanRS(
            execution, launches.get(execution.getLaunchId())))
        .collect(Collectors.toSet());
  }
}
