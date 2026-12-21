package com.epam.reportportal.base.core.tms.controller;

import com.epam.reportportal.base.core.tms.dto.TmsExecutionResultLinkParams;
import com.epam.reportportal.base.core.tms.dto.TmsExecutionResultRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRS;
import com.epam.reportportal.base.core.tms.dto.UploadAttachmentRS;
import com.epam.reportportal.base.core.tms.service.TmsExecutionResultService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Public endpoints used by an external system to read and write the result of one manual test case execution. Access
 * is granted by a signed link issued via {@link TmsExecutionResultLinkController}. The link must belong to an issuer
 * who is still enabled and may edit the project (an editor, an organization manager or an administrator); this is
 * re-checked on each call, so the read endpoint is no wider than the write ones.
 *
 * <p>CORS is enabled so a browser-based client can call these endpoints. Credentials are not used (the signature is in
 * the URL), so a wildcard origin is safe for the signature itself; because anyone holding the URL can read the
 * execution, restrict the origins with {@code rp.tms.execution-link.cors.allowed-origins} where that matters.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/v1/public/tms/project/{projectKey}/launch/{launchId}/execution/{executionId}")
@CrossOrigin(origins = "${rp.tms.execution-link.cors.allowed-origins:*}",
    methods = {RequestMethod.GET, RequestMethod.POST, RequestMethod.PATCH, RequestMethod.OPTIONS},
    allowedHeaders = "*", maxAge = 3600)
@Tag(name = "Public TMS Execution Result",
    description = "Read and write the result of a manual test case execution via a signed link")
public class PublicTmsExecutionResultController {

  private final TmsExecutionResultService tmsExecutionResultService;

  @PostMapping(value = "/attachment", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(summary = "Upload an attachment for a test case execution via a signed link")
  public UploadAttachmentRS uploadAttachment(@PathVariable String projectKey,
      @PathVariable Long launchId, @PathVariable Long executionId,
      @ParameterObject TmsExecutionResultLinkParams link, @RequestParam("file") MultipartFile file) {
    return tmsExecutionResultService.uploadAttachment(projectKey, launchId, executionId, link, file);
  }

  @GetMapping("/result")
  @Operation(summary = "Read a test case execution via a signed link",
      description = "Returns the test case (name, description, preconditions, requirements, attributes, steps) and the "
          + "current result (status, finishedAt, comment with attachments). Read only.")
  public TmsExecutionResultRS getResult(@PathVariable String projectKey,
      @PathVariable Long launchId, @PathVariable Long executionId,
      @ParameterObject TmsExecutionResultLinkParams link) {
    return tmsExecutionResultService.getResult(projectKey, launchId, executionId, link);
  }

  @PatchMapping("/result")
  @Operation(summary = "Set the result of a test case execution via a signed link",
      description = "Idempotent: repeating the same request leaves the same state. Only PASSED, FAILED and SKIPPED are "
          + "accepted. If executionComment is sent, its comment text replaces the previous one and its attachments are "
          + "added to the ones already attached; an empty executionComment is rejected (it would delete the comment).")
  public TmsTestCaseExecutionRS patchResult(@PathVariable String projectKey,
      @PathVariable Long launchId, @PathVariable Long executionId,
      @ParameterObject TmsExecutionResultLinkParams link, @Valid @RequestBody TmsTestCaseExecutionRQ request) {
    return tmsExecutionResultService.patchResult(projectKey, launchId, executionId, link, request);
  }
}
