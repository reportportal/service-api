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

package com.epam.reportportal.base.core.launch.impl;

import static com.epam.reportportal.base.infrastructure.persistence.commons.Predicates.equalTo;
import static com.epam.reportportal.base.infrastructure.persistence.commons.Predicates.not;
import static com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule.expect;
import static com.epam.reportportal.base.infrastructure.rules.commons.validation.Suppliers.formattedSupplier;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.ACCESS_DENIED;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.FORBIDDEN_OPERATION;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.LAUNCH_IS_NOT_FINISHED;
import static com.epam.reportportal.base.ws.converter.converters.LaunchConverter.TO_ACTIVITY_RESOURCE;

import com.epam.reportportal.base.core.analyzer.auto.LogIndexer;
import com.epam.reportportal.base.core.events.domain.LaunchDeletedEvent;
import com.epam.reportportal.base.core.launch.DeleteLaunchHandler;
import com.epam.reportportal.base.core.log.LogService;
import com.epam.reportportal.base.core.remover.ContentRemover;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.AttachmentRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchAttributeRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorRS;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.DeleteBulkRS;
import com.epam.reportportal.base.model.activity.LaunchActivityResource;
import com.epam.reportportal.base.reporting.OperationCompletionRS;
import com.google.common.collect.Lists;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Default implementation of {@link com.epam.reportportal.base.core.launch.DeleteLaunchHandler}
 *
 * @author Aliaksei_Makayed
 * @author Andrei_Ramanchuk
 * @author Pavel Bortnik
 */
@Service
@Transactional
@RequiredArgsConstructor
public class DeleteLaunchHandlerImpl implements DeleteLaunchHandler {

  private final ContentRemover<Launch> launchContentRemover;

  private final LaunchRepository launchRepository;

  private final LaunchAttributeRepository launchAttributeRepository;

  private final ApplicationEventPublisher eventPublisher;

  private final LogIndexer logIndexer;

  private final AttachmentRepository attachmentRepository;

  private final LogService logService;

  public OperationCompletionRS deleteLaunch(Long launchId,
      MembershipDetails membershipDetails, ReportPortalUser user) {
    Launch launch = launchRepository.findById(launchId)
        .orElseThrow(() -> new ReportPortalException(ErrorType.LAUNCH_NOT_FOUND, launchId));
    validate(launch, user, membershipDetails);
    LaunchActivityResource launchActivity = TO_ACTIVITY_RESOURCE.apply(launch);

    logIndexer.indexLaunchesRemove(membershipDetails.getProjectId(), Lists.newArrayList(launchId));
    launchContentRemover.remove(launch);
    logService.deleteLogMessageByLaunch(membershipDetails.getProjectId(), launch.getId());
    attachmentRepository.moveForDeletionByLaunchId(launchId);
    deleteAttributes(Lists.newArrayList(launch));
    launchRepository.delete(launch);

    eventPublisher.publishEvent(
        new LaunchDeletedEvent(launchActivity, user.getUserId(), user.getUsername(), membershipDetails.getOrgId()));
    return new OperationCompletionRS("Launch with ID = '" + launchId + "' successfully deleted.");
  }

  public DeleteBulkRS deleteLaunches(List<Long> ids,
      MembershipDetails membershipDetails, ReportPortalUser user) {
    List<Long> notFound = Lists.newArrayList();
    List<ReportPortalException> exceptions = Lists.newArrayList();
    List<Launch> toDelete = Lists.newArrayList();
    List<Long> launchIds = Lists.newArrayList();

    ids.forEach(id -> {
      Optional<Launch> optionalLaunch = launchRepository.findById(id);
      if (optionalLaunch.isPresent()) {
        Launch launch = optionalLaunch.get();
        try {
          validate(launch, user, membershipDetails);
          toDelete.add(launch);
          launchIds.add(id);
        } catch (ReportPortalException ex) {
          exceptions.add(ex);
        }
      } else {
        notFound.add(id);
      }
    });

    if (CollectionUtils.isNotEmpty(launchIds)) {
      List<LaunchActivityResource> launchActivities =
          toDelete.stream().map(TO_ACTIVITY_RESOURCE).collect(Collectors.toList());
      logIndexer.indexLaunchesRemove(membershipDetails.getProjectId(), launchIds);
      toDelete.forEach(launchContentRemover::remove);
      logService.deleteLogMessageByLaunchList(membershipDetails.getProjectId(), launchIds);
      attachmentRepository.moveForDeletionByLaunchIds(launchIds);
      deleteAttributes(toDelete);
      launchRepository.deleteAll(toDelete);

      launchActivities.forEach(launchActivity -> eventPublisher.publishEvent(
          new LaunchDeletedEvent(launchActivity, user.getUserId(), user.getUsername(), membershipDetails.getOrgId())));
    }

    return new DeleteBulkRS(launchIds, notFound, exceptions.stream().map(ex -> {
      ErrorRS errorResponse = new ErrorRS();
      errorResponse.setErrorType(ex.getErrorType());
      errorResponse.setMessage(ex.getMessage());
      return errorResponse;
    }).collect(Collectors.toList()));
  }

  /**
   * Removes all attributes of the launches. {@link Launch#getAttributes()} is a set, so attribute
   * rows that are equal by key, value and system flag (left by launch merge) are represented by a
   * single element. The rest are still loaded into the persistence context and reference the
   * launch, which fails the flush after the launch removal, so every row is removed explicitly.
   *
   * @param launches {@link List} of {@link Launch} to be deleted
   */
  private void deleteAttributes(List<Launch> launches) {
    launchAttributeRepository.deleteAll(launchAttributeRepository.findAllByLaunchIdIn(
        launches.stream().map(Launch::getId).collect(Collectors.toList())));
    launches.forEach(launch -> launch.getAttributes().clear());
  }

  /**
   * Validate user credentials and {@link Launch#getStatus()}
   *
   * @param launch            {@link Launch}
   * @param user              {@link ReportPortalUser}
   * @param membershipDetails {@link MembershipDetails}
   */
  private void validate(Launch launch, ReportPortalUser user,
      MembershipDetails membershipDetails) {
    expect(launch, not(l -> StatusEnum.IN_PROGRESS.equals(l.getStatus()))).verify(
        LAUNCH_IS_NOT_FINISHED,
        formattedSupplier("Unable to delete launch '{}' in progress state", launch.getId())
    );
    if (!UserRole.ADMINISTRATOR.equals(user.getUserRole())) {
      expect(launch.getProjectId(), equalTo(membershipDetails.getProjectId())).verify(
          FORBIDDEN_OPERATION,
          formattedSupplier("Target launch '{}' not under specified project '{}'", launch.getId(),
              membershipDetails.getProjectId()
          )
      );
      /* Only PROJECT_MANAGER roles could delete launches */
      if ((membershipDetails.getOrgRole().lowerThan(OrganizationRole.MANAGER)
          && membershipDetails.getProjectRole().equals(ProjectRole.VIEWER))) {
        expect(user.getUserId(), Predicate.isEqual(launch.getUserId()))
            .verify(ACCESS_DENIED,
                "You are not launch owner."
            );
      }
    }
  }


}
