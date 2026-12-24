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

package com.epam.reportportal.base.core.events.domain;

import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.LaunchModeEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Event triggered when a launch is finished.
 *
 * @author Andrei Varabyeu
 */
@Getter
@Setter
@NoArgsConstructor
public class LaunchFinishedEvent extends AbstractEvent<Void> {

  private Long id;
  private String name;
  private Long number;
  private LaunchModeEnum mode;
  private String baseUrl;
  private String orgSlug;

  /**
   * Constructs a LaunchFinishedEvent.
   *
   * @param launch The launch that finished
   * @param orgId  The organization ID
   */
  public LaunchFinishedEvent(Launch launch, Long orgId) {
    super();
    this.id = launch.getId();
    this.name = launch.getName();
    this.number = launch.getNumber();
    this.mode = launch.getMode();
    this.projectId = launch.getProjectId();
    this.organizationId = orgId;
  }

  /**
   * Constructs a system-triggered LaunchFinishedEvent with link data for notifications.
   *
   * @param launch  The launch that finished
   * @param baseUrl The base URL, may be null
   * @param orgId   The organization ID
   * @param orgSlug The organization slug, may be null
   */
  public LaunchFinishedEvent(Launch launch, String baseUrl, Long orgId, String orgSlug) {
    this(launch, orgId);
    this.baseUrl = baseUrl;
    this.orgSlug = orgSlug;
  }

  /**
   * Constructs a LaunchFinishedEvent.
   *
   * @param launch    The launch that finished
   * @param userId    The ID of the user who finished the launch
   * @param userLogin The login of the user who finished the launch
   * @param orgId     The organization ID
   */
  public LaunchFinishedEvent(Launch launch, Long userId, String userLogin, Long orgId) {
    super(userId, userLogin);
    this.id = launch.getId();
    this.name = launch.getName();
    this.number = launch.getNumber();
    this.mode = launch.getMode();
    this.projectId = launch.getProjectId();
    this.organizationId = orgId;
  }

  /**
   * Constructs a LaunchFinishedEvent.
   *
   * @param launch    The launch that finished
   * @param userId    The ID of the user who finished the launch
   * @param userLogin The login of the user who finished the launch
   * @param baseUrl   The base URL
   * @param orgId     The organization ID
   */
  public LaunchFinishedEvent(Launch launch, Long userId, String userLogin, String baseUrl,
      Long orgId) {
    this(launch, userId, userLogin, orgId);
    this.baseUrl = baseUrl;
  }

  /**
   * Constructs a LaunchFinishedEvent with org slug for notification link generation.
   *
   * @param launch    The launch that finished
   * @param userId    The ID of the user who finished the launch
   * @param userLogin The login of the user who finished the launch
   * @param baseUrl   The base URL
   * @param orgId     The organization ID
   * @param orgSlug   The organization slug
   */
  public LaunchFinishedEvent(Launch launch, Long userId, String userLogin, String baseUrl,
      Long orgId, String orgSlug) {
    this(launch, userId, userLogin, baseUrl, orgId);
    this.orgSlug = orgSlug;
  }

  /**
   * Constructs a LaunchFinishedEvent.
   *
   * @param launch  The launch that finished
   * @param user    The user who finished the launch
   * @param baseUrl The base URL
   * @param orgId   The organization ID
   */
  public LaunchFinishedEvent(Launch launch, ReportPortalUser user, String baseUrl, Long orgId) {
    this(launch, user.getUserId(), user.getUsername(), baseUrl, orgId);
  }

  /**
   * Constructs a LaunchFinishedEvent with org slug for notification link generation.
   *
   * @param launch  The launch that finished
   * @param user    The user who finished the launch
   * @param baseUrl The base URL
   * @param orgId   The organization ID
   * @param orgSlug The organization slug
   */
  public LaunchFinishedEvent(Launch launch, ReportPortalUser user, String baseUrl, Long orgId,
      String orgSlug) {
    this(launch, user, baseUrl, orgId);
    this.orgSlug = orgSlug;
  }

}
