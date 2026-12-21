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

package com.epam.reportportal.base.core.launch.util;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * Builds UI and deep links to launches and test items.
 *
 * @author <a href="mailto:ihar_kahadouski@epam.com">Ihar Kahadouski</a>
 */
@Service
@Slf4j
public class LinkGenerator {

  private static final String UI_PREFIX = "/ui/#";
  private static final String ORGANIZATIONS = "organizations/";
  private static final String PROJECTS = "/projects/";
  private static final String LAUNCHES = "/launches/all/";

  private final InstanceBaseUrlStore instanceBaseUrlStore;

  @Value("${server.servlet.context-path:/api}")
  private String pathValue;

  @Value("${rp.ui.base-url:}")
  private String uiBaseUrl;

  public LinkGenerator(InstanceBaseUrlStore instanceBaseUrlStore) {
    this.instanceBaseUrlStore = instanceBaseUrlStore;
  }

  /**
   * Generates the project-level UI path for notifications.
   *
   * @param baseUrl     the base URL, or null/empty for a relative path
   * @param orgSlug     the organization slug
   * @param projectSlug the project slug
   * @return the project UI path (e.g. {@code http://host/ui/#organizations/org/projects/proj})
   */
  public String generateProjectUiPath(String baseUrl, String orgSlug, String projectSlug) {
    if (StringUtils.isBlank(orgSlug) || StringUtils.isBlank(projectSlug)) {
      log.warn("Cannot generate project UI path: orgSlug or projectSlug is blank");
      return null;
    }
    String uiPath = UI_PREFIX + ORGANIZATIONS + orgSlug + PROJECTS + projectSlug;
    return StringUtils.isEmpty(baseUrl) ? uiPath : baseUrl + uiPath;
  }

  /**
   * Generates a launch link for the given parameters.
   *
   * @param baseUrl     the base URL
   * @param orgSlug     the organization slug
   * @param projectSlug the project slug
   * @param id          the launch ID
   * @return the generated launch link or null if baseUrl is empty
   */
  public String generateLaunchLink(String baseUrl, String orgSlug, String projectSlug, String id) {
    if (StringUtils.isEmpty(baseUrl)) {
      return null;
    }
    String projectPath = generateProjectUiPath(baseUrl, orgSlug, projectSlug);
    return projectPath == null ? null : projectPath + LAUNCHES + id;
  }

  public URI generateInvitationUrl(HttpServletRequest httpServletRequest, String invitationId) {
    var baseUrl = composeBaseUrl(httpServletRequest);
    return URI.create(baseUrl + "/ui/#registration?uuid=" + invitationId);
  }

  /**
   * Composes the instance base URL from the request and remembers it in {@link InstanceBaseUrlStore},
   * so that links can also be built outside a request (e.g. by scheduled jobs).
   *
   * @param request the current request
   * @return the instance base URL
   */
  public String composeBaseUrl(HttpServletRequest request) {
    String processedPath = "/".equals(pathValue) ? null : pathValue.replace("/api", "");
    String baseUrl = ServletUriComponentsBuilder.fromRequest(request)
        .replacePath(processedPath)
        .replaceQuery(null)
        .build()
        .toUri()
        .toASCIIString();
    instanceBaseUrlStore.remember(baseUrl);
    return baseUrl;
  }

  /**
   * Logs once at startup when {@code rp.ui.base-url} is missing: without it password-restore e-mails are not sent.
   */
  @EventListener(ApplicationReadyEvent.class)
  public void checkUiBaseUrl() {
    if (StringUtils.isBlank(uiBaseUrl)) {
      log.error("rp.ui.base-url (RP_UI_BASE_URL) is not set: password-restore e-mails are not sent. Set it to the"
          + " public URL of this instance, e.g. https://rp.example.com");
    }
  }

  /**
   * The base URL for links e-mailed from unauthenticated flows (password restore). Only the configured
   * {@code rp.ui.base-url} is used: the request host ({@code Host}, {@code X-Forwarded-Host}) is chosen by the caller,
   * so a link built from it could point at an attacker's server.
   *
   * @return the configured base URL without a trailing slash, or empty when {@code rp.ui.base-url} is not set
   */
  public Optional<String> configuredUiBaseUrl() {
    if (StringUtils.isBlank(uiBaseUrl)) {
      log.debug("rp.ui.base-url is not set; no e-mail link is built");
      return Optional.empty();
    }
    return Optional.of(StringUtils.removeEnd(uiBaseUrl.trim(), "/"));
  }
}
