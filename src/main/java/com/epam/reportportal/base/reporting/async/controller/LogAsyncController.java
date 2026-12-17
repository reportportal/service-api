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

package com.epam.reportportal.base.reporting.async.controller;


import static com.epam.reportportal.base.auth.permissions.Permissions.ALLOWED_TO_EDIT_PROJECT;
import static com.epam.reportportal.base.util.ControllerUtils.findByFileName;
import static com.epam.reportportal.base.util.ControllerUtils.getUploadedFiles;
import static com.epam.reportportal.base.util.ControllerUtils.validateSaveRQ;
import static org.springframework.http.HttpStatus.CREATED;

import com.epam.reportportal.base.core.log.CreateLogHandler;
import com.epam.reportportal.base.core.logging.HttpLogging;
import com.epam.reportportal.base.infrastructure.persistence.commons.Predicates;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule;
import com.epam.reportportal.base.infrastructure.rules.commons.validation.Suppliers;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.reporting.BatchElementCreatedRS;
import com.epam.reportportal.base.reporting.BatchSaveOperatingRS;
import com.epam.reportportal.base.reporting.Constants;
import com.epam.reportportal.base.reporting.EntryCreatedAsyncRS;
import com.epam.reportportal.base.reporting.SaveLogRQ;
import com.epam.reportportal.base.util.LogSanitizer;
import com.epam.reportportal.base.util.ProjectExtractor;
import com.epam.reportportal.base.ws.converter.converters.MultipartJsonConverter;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Part;
import jakarta.validation.Validator;
import org.apache.commons.collections4.MultiValuedMap;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * REST controller for asynchronous log creation endpoints.
 *
 * @author Pavel Bortnik
 */
@RestController
@RequestMapping("/v2/{projectKey}/log")
@PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
@Tag(name = "Log Async", description = "Logs Async API collection")
public class LogAsyncController {

  private static final Logger LOGGER = LoggerFactory.getLogger(LogAsyncController.class);

  private final ProjectExtractor projectExtractor;
  private final CreateLogHandler createLogHandler;
  private final Validator validator;
  private final MultipartJsonConverter multipartJsonConverter;

  @Autowired
  public LogAsyncController(ProjectExtractor projectExtractor,
      @Qualifier("logProducer") CreateLogHandler createLogHandler, Validator validator,
      MultipartJsonConverter multipartJsonConverter) {
    this.multipartJsonConverter = multipartJsonConverter;
    this.projectExtractor = projectExtractor;
    this.createLogHandler = createLogHandler;
    this.validator = validator;
  }

  /**
   * @deprecated in favour of {@link LogAsyncController#createLogEntry(String, SaveLogRQ, ReportPortalUser)} because of
   * mapping collisions
   */
  /* Report client API */
  @Deprecated
  @HttpLogging
  @PostMapping(consumes = {MediaType.APPLICATION_JSON_VALUE})
  @ResponseStatus(CREATED)
  @Hidden
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  public EntryCreatedAsyncRS createLog(@PathVariable String projectKey,
      @RequestBody SaveLogRQ createLogRQ,
      @AuthenticationPrincipal ReportPortalUser user) {
    validateSaveRQ(validator, createLogRQ);
    return createLogHandler.createLog(createLogRQ, null,
        projectExtractor.extractMembershipDetails(user, projectKey));
  }

  @HttpLogging
  @PostMapping(value = "/entry", consumes = {MediaType.APPLICATION_JSON_VALUE})
  @ResponseStatus(CREATED)
  @Operation(description = "Create log")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  public EntryCreatedAsyncRS createLogEntry(@PathVariable String projectKey,
      @RequestBody SaveLogRQ createLogRQ,
      @AuthenticationPrincipal ReportPortalUser user) {
    validateSaveRQ(validator, createLogRQ);
    return createLogHandler.createLog(createLogRQ, null,
        projectExtractor.extractMembershipDetails(user, projectKey));
  }

  @HttpLogging
  @PostMapping(consumes = {MediaType.MULTIPART_FORM_DATA_VALUE})
  @Operation(description = "Create log (batching operation)")
  // Specific handler should be added for springfox in case of similar POST
  // request mappings
  //	@Async
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  public ResponseEntity<BatchSaveOperatingRS> createLog(@PathVariable String projectKey,
      @RequestPart(value = Constants.LOG_REQUEST_JSON_PART)
      @Schema(implementation = SaveLogRQ[].class) Part createLogRqPart,
      HttpServletRequest request,
      @AuthenticationPrincipal ReportPortalUser user) {

    var membershipDetails = projectExtractor.extractMembershipDetails(user, projectKey);
    SaveLogRQ[] createLogRqs = ArrayUtils.nullToEmpty(
        multipartJsonConverter.convert(createLogRqPart, SaveLogRQ[].class), SaveLogRQ[].class);
    /*
     * Since this is multipart request we can retrieve list of uploaded
     * attachments
     */
    MultiValuedMap<String, MultipartFile> uploadedFiles = getUploadedFiles(request);
    BatchSaveOperatingRS response = new BatchSaveOperatingRS();
    EntryCreatedAsyncRS responseItem;
    /* Go through all provided save log request items */
    for (SaveLogRQ createLogRq : createLogRqs) {
      try {
        validateSaveRQ(validator, createLogRq);
        String filename = createLogRq.getFile() == null ? null : createLogRq.getFile().getName();
        if (StringUtils.isEmpty(filename)) {
          /*
           * There is no filename in request. Use simple save
           * method
           */
          responseItem = createLogHandler.createLog(createLogRq, null, membershipDetails);
        } else {
          /* Find by request part */
          MultipartFile data = findByFileName(filename, uploadedFiles);
          BusinessRule.expect(data, Predicates.notNull()).verify(
              ErrorType.BINARY_DATA_CANNOT_BE_SAVED,
              Suppliers.formattedSupplier("There is no request part or file with name {}", filename)
          );
          /*
           * If provided content type is null or this is octet
           * stream, try to detect real content type of binary
           * data
           */
          responseItem = createLogHandler.createLog(createLogRq, data, membershipDetails);
        }
        response.addResponse(new BatchElementCreatedRS(responseItem.getId()));
      } catch (Exception e) {
        // The exception text can carry raw request values: log it with CR and LF escaped, stack trace included.
        LOGGER.error("Unable to save log from the batch request: {}",
            LogSanitizer.singleLine(ExceptionUtils.getStackTrace(e)));
        response.addResponse(new BatchElementCreatedRS(ExceptionUtils.getMessage(e), null));
      }
    }
    return new ResponseEntity<>(response, CREATED);
  }
}
