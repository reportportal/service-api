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

package com.epam.reportportal.base.demodata;

import static com.epam.reportportal.base.auth.permissions.Permissions.IS_ADMIN;
import static org.springframework.http.HttpStatus.ACCEPTED;
import static org.springframework.http.HttpStatus.OK;

import com.epam.reportportal.base.demodata.world.DemoJobStatus;
import com.epam.reportportal.base.demodata.world.DemoWorldOrgService;
import com.epam.reportportal.base.demodata.world.DemoWorldStatus;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorRS;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The demo data of an organization ("demo world" in the code): its projects with their demo data. For an
 * administrator, and for a manager of the organization given by {@code orgId}; a call without {@code orgId} means the
 * default organization and is for administrators only.
 */
@RestController
@RequestMapping("/v1/demo/world")
@PreAuthorize(DemoWorldController.ADMIN_OR_ORGANIZATION_MANAGER)
@Tag(name = "Demo Data", description = "Demo data API collection")
@RequiredArgsConstructor
class DemoWorldController {

  /**
   * An administrator, or a manager of the organization {@code orgId}; the administrator is checked first, since the
   * manager check refuses a user who is not in the organization.
   */
  static final String ADMIN_OR_ORGANIZATION_MANAGER =
      IS_ADMIN + "||(#orgId != null && hasPermission(#orgId, 'organizationManager'))";

  private final DemoWorldOrgService worldService;

  @GetMapping
  @ResponseStatus(OK)
  @Operation(summary = "Get the demo world of an organization",
      description = "Its projects (whether each exists and holds its demo data), what would make a generation answer "
          + "409, and the running world job.")
  public DemoWorldStatus status(
      @Parameter(description = "Organization id; required for a manager of the organization. Without it, the "
          + "default organization, for administrators only")
      @RequestParam(value = "orgId", required = false) Long orgId) {
    return worldService.status(orgId);
  }

  @PostMapping
  @ResponseStatus(ACCEPTED)
  @Operation(summary = "Generate the demo world of an organization",
      description = "Creates the demo projects in an existing organization, the default one unless an id is given, "
          + "and writes each project's demo data; it creates no user. Runs as a job: follow it with "
          + "GET /v1/demo/jobs/{id}.",
      responses = {
          @ApiResponse(responseCode = "202", description = "The job is queued"),
          @ApiResponse(responseCode = "409", description = "Error code 40913 (DEMO_DATA_CONFLICT): a demo project "
              + "exists already, or a world job is running. The message is a "
              + "sentence for the user.", content = @Content(schema = @Schema(implementation = ErrorRS.class))),
          @ApiResponse(responseCode = "503", description = "Error code 50301 (DEMO_DATA_BUSY): too many demo data jobs "
              + "are waiting.", content = @Content(schema = @Schema(implementation = ErrorRS.class)))})
  public DemoJobStatus generate(
      @Parameter(description = "Organization id; required for a manager of the organization. Without it, the "
          + "default organization, for administrators only")
      @RequestParam(value = "orgId", required = false) Long orgId,
      @AuthenticationPrincipal ReportPortalUser user) {
    return worldService.generate(orgId, user);
  }

  @DeleteMapping
  @ResponseStatus(ACCEPTED)
  @Operation(summary = "Delete the demo world of an organization",
      description = "Checks everything first; then deletes the demo data of the existing projects (the projects stay), "
          + "and the generated projects; no user is deleted. Runs as a job: follow it "
          + "with GET /v1/demo/jobs/{id}; its notes list what was kept and why.",
      responses = {
          @ApiResponse(responseCode = "202", description = "The job is queued"),
          @ApiResponse(responseCode = "409", description = "Error code 40913 (DEMO_DATA_CONFLICT): a generated "
              + "project holds objects that are not demo data, and nothing was deleted; or a world job is running.",
              content = @Content(schema = @Schema(implementation = ErrorRS.class))),
          @ApiResponse(responseCode = "503", description = "Error code 50301 (DEMO_DATA_BUSY): too many demo data jobs "
              + "are waiting.", content = @Content(schema = @Schema(implementation = ErrorRS.class)))})
  public DemoJobStatus delete(
      @Parameter(description = "Organization id; required for a manager of the organization. Without it, the "
          + "default organization, for administrators only")
      @RequestParam(value = "orgId", required = false) Long orgId,
      @AuthenticationPrincipal ReportPortalUser user) {
    return worldService.delete(orgId, user);
  }
}
