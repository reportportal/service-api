package com.epam.reportportal.base.core.tms.mapper;

import com.epam.reportportal.base.core.tms.dto.CreateTmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.CreateTmsManualLaunchRS;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchExecutionStatisticRS;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchRS;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchTestPlanMilestoneRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteTestCaseExecutionError;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteTestCaseExecutionsResultRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchManualLaunchOperationError;
import com.epam.reportportal.base.core.tms.dto.batch.BatchManualLaunchOperationResultRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationResultRS;
import com.epam.reportportal.base.core.tms.mapper.config.CommonMapperConfig;
import com.epam.reportportal.base.core.tms.service.TmsDisplayIdService;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.LaunchAttribute;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsMilestone;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestPlan;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.reporting.AttributeResource;
import java.util.HashSet;
import java.util.List;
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

@Mapper(config = CommonMapperConfig.class)
public abstract class TmsManualLaunchMapper {

  private static final String QUICK_LAUNCH_EXPRESSION = "java(com.epam.reportportal.base."
      + "infrastructure.persistence.entity.tms.TmsQuickLaunch.isQuickLaunch(launch))";

  @Autowired
  protected TmsDisplayIdService tmsDisplayIdService;

  @Mapping(target = "id", source = "launch.id")
  @Mapping(target = "name", source = "launch.name")
  @Mapping(target = "description", source = "launch.description")
  @Mapping(target = "owner.id", source = "launch.userId")
  @Mapping(target = "type", expression = "java(launch.getLaunchType() != null ? launch.getLaunchType().name() : null)")
  @Mapping(target = "startTime", source = "launch.startTime")
  @Mapping(target = "endTime", source = "launch.endTime")
  @Mapping(target = "createdAt", expression = "java(launch.getLastModified() != null ? launch.getLastModified().toString() : null)")
  @Mapping(target = "number", source = "launch.number")
  @Mapping(target = "mode", source = "launch.mode")
  @Mapping(target = "testPlan.id", source = "launch.testPlanId")
  @Mapping(target = "attributes", source = "launch.attributes", qualifiedByName = "publicLaunchAttributes")
  @Mapping(target = "retentionPolicy", source = "launch.retentionPolicy")
  @Mapping(target = "executionStatistic", source = "testCaseExecutionStatistic")
  @Mapping(target = "displayId", source = "launch.displayId")
  @Mapping(target = "quickLaunch", expression = QUICK_LAUNCH_EXPRESSION)
  public abstract TmsManualLaunchRS convert(Launch launch,
      TmsManualLaunchExecutionStatisticRS testCaseExecutionStatistic);

  @Mapping(target = "id", source = "launch.id")
  @Mapping(target = "name", source = "launch.name")
  @Mapping(target = "description", source = "launch.description")
  @Mapping(target = "owner.id", source = "launch.userId")
  @Mapping(target = "type", expression = "java(launch.getLaunchType() != null ? launch.getLaunchType().name() : null)")
  @Mapping(target = "startTime", source = "launch.startTime")
  @Mapping(target = "endTime", source = "launch.endTime")
  @Mapping(target = "createdAt", expression = "java(launch.getLastModified() != null ? launch.getLastModified().toString() : null)")
  @Mapping(target = "number", source = "launch.number")
  @Mapping(target = "mode", source = "launch.mode")
  @Mapping(target = "testPlan.id", source = "launch.testPlanId")
  @Mapping(target = "attributes", source = "launch.attributes", qualifiedByName = "publicLaunchAttributes")
  @Mapping(target = "retentionPolicy", source = "launch.retentionPolicy")
  @Mapping(target = "executionStatistic.total", source = "batchTestCaseOperationResultRS.successCount")
  @Mapping(target = "executionStatistic.toRun", source = "batchTestCaseOperationResultRS.successCount")
  @Mapping(target = "displayId", source = "launch.displayId")
  // test cases that could not be added (e.g. deleted from the library) are reported here
  @Mapping(target = "addTestCasesStatistic", source = "batchTestCaseOperationResultRS")
  public abstract CreateTmsManualLaunchRS convertToCreateTmsManualLaunchRS(Launch launch,
      BatchTestCaseOperationResultRS batchTestCaseOperationResultRS);

  /**
   * Convert launch with user and test plan maps to response DTO
   */
  @Mapping(target = "id", source = "launch.id")
  @Mapping(target = "name", source = "launch.name")
  @Mapping(target = "description", source = "launch.description")
  @Mapping(target = "owner.id", source = "user.id")
  @Mapping(target = "owner.email", source = "user.email")
  @Mapping(target = "type", expression = "java(launch.getLaunchType() != null ? launch.getLaunchType().name() : null)")
  @Mapping(target = "startTime", source = "launch.startTime")
  @Mapping(target = "endTime", source = "launch.endTime")
  @Mapping(target = "createdAt", expression = "java(launch.getLastModified() != null ? launch.getLastModified().toString() : null)")
  @Mapping(target = "number", source = "launch.number")
  @Mapping(target = "mode", source = "launch.mode")
  @Mapping(target = "testPlan.id", source = "testPlan.id")
  @Mapping(target = "testPlan.name", source = "testPlan.name")
  @Mapping(target = "testPlan.milestone", source = "testPlan.milestone",
      qualifiedByName = "launchTestPlanMilestone")
  @Mapping(target = "attributes", source = "launch.attributes", qualifiedByName = "publicLaunchAttributes")
  @Mapping(target = "retentionPolicy", source = "launch.retentionPolicy")
  @Mapping(target = "executionStatistic", source = "testCaseExecutionStatistic")
  @Mapping(target = "displayId", source = "launch.displayId")
  @Mapping(target = "quickLaunch", expression = QUICK_LAUNCH_EXPRESSION)
  public abstract TmsManualLaunchRS convert(Launch launch,
      TmsManualLaunchExecutionStatisticRS testCaseExecutionStatistic,
      User user,
      TmsTestPlan testPlan);

  @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE,
      nullValueCheckStrategy = NullValueCheckStrategy.ALWAYS)
  @Mapping(target = "attributes", ignore = true)
  @Mapping(target = "retentionPolicy", ignore = true)
  @Mapping(target = "testPlanId", ignore = true)
  @Mapping(target = "displayId", ignore = true)
  public abstract void patch(@MappingTarget Launch existingLaunch, TmsManualLaunchRQ request);

  /**
   * The Milestone of the launch's Test Plan, so Edit Launch can preselect it without loading the
   * plan. Null when the plan has no Milestone.
   */
  @Named("launchTestPlanMilestone")
  protected TmsManualLaunchTestPlanMilestoneRS toLaunchTestPlanMilestone(TmsMilestone milestone) {
    if (milestone == null) {
      return null;
    }
    return new TmsManualLaunchTestPlanMilestoneRS(milestone.getId(), milestone.getName());
  }

  @Named("publicLaunchAttributes")
  protected Set<AttributeResource> toPublicAttributes(Set<LaunchAttribute> attributes) {
    if (attributes == null) {
      return null;
    }
    return attributes.stream()
        .filter(attribute -> !Boolean.TRUE.equals(attribute.isSystem()))
        .map(attribute -> new AttributeResource(attribute.getKey(), attribute.getValue()))
        .collect(Collectors.toCollection(HashSet::new));
  }

  @Mapping(target = "attributes", ignore = true)
  @Mapping(target = "uuid",
      expression = "java(java.util.Optional.ofNullable(request.getUuid()).orElse(java.util.UUID.randomUUID().toString()))")
  @Mapping(target = "startTime",
      expression = "java(request.getStartTime() == null ? java.time.Instant.now() : java.time.Instant.parse(request.getStartTime()))")
  @Mapping(target = "mode",
      expression = "java(request.getMode() == null ? "
          + "com.epam.reportportal.base.infrastructure.persistence.entity.enums.LaunchModeEnum.DEFAULT : "
          + "com.epam.reportportal.base.infrastructure.persistence.entity.enums.LaunchModeEnum.findByName(request.getMode().name()).orElseThrow())")
  @Mapping(target = "testPlanId", source = "request.testPlan.id")
  @Mapping(target = "userId", source = "user.userId")
  @Mapping(target = "displayId", expression = "java(tmsDisplayIdService.generateManualLaunchDisplayId(projectId))")
  public abstract Launch convertFromCreateTmsManualLaunchRQ(Long projectId, ReportPortalUser user,
      CreateTmsManualLaunchRQ request);

  public BatchManualLaunchOperationResultRS convertToBatchDeleteResponse(List<Long> launchIds,
      List<Long> successLaunchIds, List<BatchManualLaunchOperationError> errors) {
    return BatchManualLaunchOperationResultRS.builder()
        .totalCount(launchIds.size())
        .successCount(successLaunchIds.size())
        .failureCount(errors.size())
        .successLaunchIds(successLaunchIds)
        .errors(errors)
        .build();
  }

  public BatchDeleteTestCaseExecutionsResultRS convertToBatchDeleteExecutionsResponse(
      List<Long> requestedExecutionIds, List<Long> successExecutionIds,
      List<BatchDeleteTestCaseExecutionError> errors) {
    return BatchDeleteTestCaseExecutionsResultRS.builder()
        .totalCount(requestedExecutionIds.size())
        .successCount(successExecutionIds.size())
        .failureCount(errors.size())
        .successExecutionIds(successExecutionIds)
        .errors(errors)
        .build();
  }
}
