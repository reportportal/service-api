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

import static com.epam.reportportal.base.ws.converter.converters.LaunchConverter.TO_ACTIVITY_RESOURCE;

import com.epam.reportportal.base.core.events.domain.LaunchStartedEvent;
import com.epam.reportportal.base.core.launch.StartLaunchHandler;
import com.epam.reportportal.base.core.launch.attribute.LaunchAttributeHandlerService;
import com.epam.reportportal.base.core.launch.rerun.RerunHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository.LaunchGeneratedValues;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.StartLaunchRQ;
import com.epam.reportportal.base.reporting.StartLaunchRS;
import com.epam.reportportal.base.ws.converter.builders.LaunchBuilder;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Default implementation of {@link com.epam.reportportal.base.core.launch.StartLaunchHandler}
 *
 * @author Andrei Varabyeu
 */
@Service
@Primary
@Transactional
public class StartLaunchHandlerImpl implements StartLaunchHandler {

  private final LaunchRepository launchRepository;
  private final ApplicationEventPublisher eventPublisher;
  private final RerunHandler rerunHandler;
  private final LaunchAttributeHandlerService launchAttributeHandlerService;

  @Autowired
  public StartLaunchHandlerImpl(LaunchRepository launchRepository,
      ApplicationEventPublisher eventPublisher, RerunHandler rerunHandler,
      LaunchAttributeHandlerService launchAttributeHandlerService) {
    this.launchRepository = launchRepository;
    this.eventPublisher = eventPublisher;
    this.rerunHandler = rerunHandler;
    this.launchAttributeHandlerService = launchAttributeHandlerService;
  }

  @Override
  @Transactional
  public StartLaunchRS startLaunch(ReportPortalUser user, MembershipDetails membershipDetails,
      StartLaunchRQ request) {

    final Launch savedLaunch = Optional.of(request.isRerun()).filter(Boolean::booleanValue)
        .map(rerun -> rerunHandler.handleLaunch(request, membershipDetails.getProjectId(), user))
        .orElseGet(() -> {
          Launch launch =
              new LaunchBuilder().addStartRQ(request).addAttributes(request.getAttributes())
                  .addProject(membershipDetails.getProjectId()).addUserId(user.getUserId()).get();
          launchAttributeHandlerService.handleLaunchStart(launch);
          launchRepository.save(launch);
          readGeneratedValues(launch);
          return launch;
        });

    eventPublisher.publishEvent(
        new LaunchStartedEvent(TO_ACTIVITY_RESOURCE.apply(savedLaunch), user.getUserId(),
            user.getUsername(), membershipDetails.getOrgId()
        ));

    StartLaunchRS response = new StartLaunchRS();
    response.setId(savedLaunch.getUuid());
    response.setNumber(savedLaunch.getNumber());
    return response;
  }

  /**
   * Copies the values the insert triggers assigned to the new launch (its number and approximate duration) into the
   * entity. Only these two columns are read, instead of a refresh of the launch with all its attributes.
   * <p>
   * The persistence context still holds the values of the entity as they were inserted, without the generated ones,
   * and would write them over the row with the next update of the launch. So the launch is detached first: the rest
   * of the method only reads it, and whoever needs the launch later in the same transaction loads the current row.
   */
  private void readGeneratedValues(Launch launch) {
    // nothing of the new launch may stay unwritten when it leaves the persistence context
    launchRepository.flush();
    LaunchGeneratedValues generated = launchRepository.findGeneratedValuesById(launch.getId())
        .orElseThrow(() -> new ReportPortalException(ErrorType.LAUNCH_NOT_FOUND, launch.getUuid()));
    launchRepository.detach(launch);
    launch.setNumber(generated.getNumber());
    launch.setApproximateDuration(generated.getApproximateDuration());
  }
}
