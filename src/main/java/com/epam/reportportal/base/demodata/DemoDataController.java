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

package com.epam.reportportal.base.demodata;

import static com.epam.reportportal.base.auth.permissions.Permissions.ALLOWED_TO_EDIT_PROJECT;
import static org.springframework.http.HttpStatus.OK;

import com.epam.reportportal.base.demodata.model.DemoDataRq;
import com.epam.reportportal.base.demodata.model.DemoDataRs;
import com.epam.reportportal.base.demodata.world.DemoWorldDeleteService.DeleteResult;
import com.epam.reportportal.base.demodata.world.DemoWorldGenerator;
import com.epam.reportportal.base.demodata.world.DemoWorldGenerator.Generated;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorRS;
import com.epam.reportportal.base.util.ProjectExtractor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Demo data of a project: the start pack of the demo world, generated and deleted. Both run with the project's
 * MANAGER-level membership, so a project EDITOR may use them.
 *
 * @author Ihar Kahadouski
 */
@RestController
@RequestMapping("/v1/demo/{projectKey}")
@PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
@Tag(name = "Demo Data", description = "Demo data API collection")
@RequiredArgsConstructor
class DemoDataController {

  private final DemoWorldGenerator generator;
  private final ProjectExtractor projectExtractor;

  @PostMapping("/generate")
  @ResponseStatus(OK)
  @Operation(summary = "Generate the demo data of the project",
      description = "Writes the start pack of the demo world: settings, TMS library, launches with defect decisions, "
          + "dashboards, TMS plans and runs, dated back from now. Answers 409 while the demo data is in the project.",
      responses = {
          @ApiResponse(responseCode = "200", description = "The demo data was generated"),
          @ApiResponse(responseCode = "409", description = "Error code 40913 (DEMO_DATA_CONFLICT): the demo data is "
              + "already in the project, or a filter, dashboard or test library folder with a demo data name exists "
              + "and is not demo data. The message is a sentence for the user.",
              content = @Content(schema = @Schema(implementation = ErrorRS.class), examples = @ExampleObject(
                  name = "Demo data already generated", value = """
                      {
                        "errorCode": 40913,
                        "message": "Demo data is already in the project. Delete it to generate it again."
                      }""")))})
  public DemoDataRs generate(@PathVariable String projectKey, @Validated @RequestBody DemoDataRq demoDataRq,
      @AuthenticationPrincipal ReportPortalUser user) {
    Generated generated = generator.generate(demoDataRq.isCreateDashboard(), user,
        projectExtractor.extractProjectDetailsAdmin(projectKey));
    DemoDataRs rs = new DemoDataRs();
    rs.setLaunchIds(generated.launchIds());
    rs.setDashboardId(generated.dashboardId());
    return rs;
  }

  @DeleteMapping
  @ResponseStatus(OK)
  @Operation(summary = "Delete the demo data of the project",
      description = "Deletes what the start pack wrote, found by its markers. Objects that something outside the "
          + "demo data still uses are kept and listed. When none of its launches, runs or dashboards is in the "
          + "project, the start pack was not generated there and nothing is deleted.")
  public DeleteResult delete(@PathVariable String projectKey, @AuthenticationPrincipal ReportPortalUser user) {
    return generator.delete(user, projectExtractor.extractProjectDetailsAdmin(projectKey));
  }
}
