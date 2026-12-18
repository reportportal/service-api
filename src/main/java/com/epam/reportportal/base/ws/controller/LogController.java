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

package com.epam.reportportal.base.ws.controller;


import static com.epam.reportportal.base.auth.permissions.Permissions.ALLOWED_TO_EDIT_PROJECT;
import static com.epam.reportportal.base.auth.permissions.Permissions.ALLOWED_TO_VIEW_PROJECT;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition.UNDR;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.TestItemCriteriaConstant.CRITERIA_PATH;
import static com.epam.reportportal.base.util.ControllerUtils.findByFileName;
import static com.epam.reportportal.base.util.ControllerUtils.getUploadedFiles;
import static com.epam.reportportal.base.util.ControllerUtils.validateSaveRQ;
import static com.epam.reportportal.base.ws.resolver.FilterCriteriaResolver.DEFAULT_FILTER_PREFIX;
import static org.springframework.http.HttpStatus.CREATED;
import static org.springframework.http.HttpStatus.OK;

import com.epam.reportportal.base.core.analyzer.auto.SearchLogService;
import com.epam.reportportal.base.core.log.CreateLogHandler;
import com.epam.reportportal.base.core.log.DeleteLogHandler;
import com.epam.reportportal.base.core.log.GetLogHandler;
import com.epam.reportportal.base.core.log.impl.PagedLogResource;
import com.epam.reportportal.base.infrastructure.persistence.commons.Predicates;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.entity.log.Log;
import com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule;
import com.epam.reportportal.base.infrastructure.rules.commons.validation.Suppliers;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.model.Page;
import com.epam.reportportal.base.model.log.GetLogsUnderRq;
import com.epam.reportportal.base.model.log.LogResource;
import com.epam.reportportal.base.model.log.SearchLogRq;
import com.epam.reportportal.base.model.log.SearchLogRs;
import com.epam.reportportal.base.reporting.BatchElementCreatedRS;
import com.epam.reportportal.base.reporting.BatchSaveOperatingRS;
import com.epam.reportportal.base.reporting.Constants;
import com.epam.reportportal.base.reporting.EntryCreatedAsyncRS;
import com.epam.reportportal.base.reporting.OperationCompletionRS;
import com.epam.reportportal.base.reporting.SaveLogRQ;
import com.epam.reportportal.base.util.ProjectExtractor;
import com.epam.reportportal.base.ws.converter.converters.MultipartJsonConverter;
import com.epam.reportportal.base.ws.resolver.FilterFor;
import com.epam.reportportal.base.ws.resolver.SortFor;
import com.google.common.collect.ImmutableMap;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Part;
import jakarta.validation.Validator;
import java.io.Serializable;
import java.util.List;
import java.util.Map;
import org.apache.commons.collections4.MultiValuedMap;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.SortDefault;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * REST API for log entries, pages, and attachment uploads.
 *
 * @author Pavel Bortnik
 */
@RestController
@RequestMapping("/v1/{projectKey}/log")
@Tag(name = "Log", description = "Logs API collection")
public class LogController {

  private static final Logger LOGGER = LoggerFactory.getLogger(LogController.class);

  private final ProjectExtractor projectExtractor;
  private final CreateLogHandler createLogHandler;
  private final DeleteLogHandler deleteLogHandler;
  private final GetLogHandler getLogHandler;
  private final SearchLogService searchLogService;
  private final Validator validator;
  private final MultipartJsonConverter multipartJsonConverter;

  @Autowired
  public LogController(ProjectExtractor projectExtractor,
      @Autowired CreateLogHandler createLogHandler, DeleteLogHandler deleteLogHandler,
      GetLogHandler getLogHandler, SearchLogService searchLogService, Validator validator,
      MultipartJsonConverter multipartJsonConverter) {
    this.multipartJsonConverter = multipartJsonConverter;
    this.projectExtractor = projectExtractor;
    this.createLogHandler = createLogHandler;
    this.deleteLogHandler = deleteLogHandler;
    this.getLogHandler = getLogHandler;
    this.searchLogService = searchLogService;
    this.validator = validator;
  }

  /**
   * @deprecated in favour of {@link LogController#createLogEntry(String, SaveLogRQ, ReportPortalUser)} because of
   * mapping collisions
   */
  /* Report client API */
  @Deprecated
  @PostMapping(consumes = {MediaType.APPLICATION_JSON_VALUE})
  @ResponseStatus(CREATED)
  @Hidden
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  public EntryCreatedAsyncRS createLog(@PathVariable String projectKey,
      @RequestBody SaveLogRQ createLogRQ, @AuthenticationPrincipal ReportPortalUser user) {
    validateSaveRQ(validator, createLogRQ);
    return createLogHandler.createLog(createLogRQ, null,
        projectExtractor.extractMembershipDetails(user, projectKey)
    );
  }

  /* Report client API */
  @PostMapping(value = "/entry", consumes = {MediaType.APPLICATION_JSON_VALUE})
  @ResponseStatus(CREATED)
  @Operation(summary = "Create log")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  public EntryCreatedAsyncRS createLogEntry(@PathVariable String projectKey,
      @RequestBody SaveLogRQ createLogRQ, @AuthenticationPrincipal ReportPortalUser user) {
    validateSaveRQ(validator, createLogRQ);
    return createLogHandler.createLog(createLogRQ, null,
        projectExtractor.extractMembershipDetails(user, projectKey)
    );
  }

  @PostMapping(consumes = {MediaType.MULTIPART_FORM_DATA_VALUE})
  @Operation(summary = "Create log (batching operation)")
  // Specific handler should be added for springfox in case of similar POST
  // request mappings
  //	@Async
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  public ResponseEntity<BatchSaveOperatingRS> createLog(@PathVariable String projectKey,
      @RequestPart(value = Constants.LOG_REQUEST_JSON_PART)
      @Schema(implementation = SaveLogRQ[].class) Part createLogRqPart,
      HttpServletRequest request, @AuthenticationPrincipal ReportPortalUser user) {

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
          BusinessRule.expect(data, Predicates.notNull())
              .verify(ErrorType.BINARY_DATA_CANNOT_BE_SAVED,
                  Suppliers.formattedSupplier("There is no request part or file with name {}",
                      filename
                  )
              );
          /*
           * If provided content type is null or this is octet
           * stream, try to detect real content type of binary
           * data
           */
          //noinspection ConstantConditions
          responseItem = createLogHandler.createLog(createLogRq, data, membershipDetails);
        }
        response.addResponse(new BatchElementCreatedRS(responseItem.getId()));
      } catch (Exception e) {
        LOGGER.error("Unable to save log from the batch request", e);
        response.addResponse(new BatchElementCreatedRS(ExceptionUtils.getMessage(e), null));
      }
    }
    return new ResponseEntity<>(response, CREATED);
  }


  /* Frontend API */

  @RequestMapping(value = "/{logId}", method = RequestMethod.DELETE)
  @Operation(summary = "Delete log")
  @Transactional
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  public OperationCompletionRS deleteLog(@PathVariable String projectKey, @PathVariable Long logId,
      @AuthenticationPrincipal ReportPortalUser user) {
    return deleteLogHandler.deleteLog(logId,
        projectExtractor.extractMembershipDetails(user, projectKey), user
    );
  }

  @RequestMapping(method = RequestMethod.GET)
  @Operation(summary = "Get logs by filter")
  @Transactional(readOnly = true)
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  public Page<LogResource> getLogs(@PathVariable String projectKey,
      @RequestParam(value = DEFAULT_FILTER_PREFIX + UNDR + CRITERIA_PATH, required = false)
      String underPath, @FilterFor(Log.class) Filter filter,
      @SortDefault({"logTime"}) @SortFor(Log.class) Pageable pageable,
      @AuthenticationPrincipal ReportPortalUser user) {
    return getLogHandler.getLogs(underPath,
        projectExtractor.extractMembershipDetails(user, projectKey), filter, pageable
    );
  }

  @PostMapping(value = "/under")
  @Operation(summary = "Get logs under items")
  @Transactional(readOnly = true)
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  public Map<Long, List<LogResource>> getLogsUnder(@PathVariable String projectKey,
      @RequestBody GetLogsUnderRq logsUnderRq, @AuthenticationPrincipal ReportPortalUser user) {
    return getLogHandler.getLogs(logsUnderRq,
        projectExtractor.extractMembershipDetails(user, projectKey)
    );
  }

  @GetMapping(value = "/{logId}/page")
  @Operation(summary = "Get logs by filter")
  @Transactional(readOnly = true)
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  public Map<String, Serializable> getPageNumber(@PathVariable String projectKey,
      @PathVariable Long logId, @FilterFor(Log.class) Filter filter,
      @SortFor(Log.class) Pageable pageable, @AuthenticationPrincipal ReportPortalUser user) {
    return ImmutableMap.<String, Serializable>builder().put("number",
        getLogHandler.getPageNumber(logId,
            projectExtractor.extractMembershipDetails(user, projectKey), filter, pageable
        )
    ).build();
  }

  @GetMapping(value = "/{logId}")
  @Operation(summary = "Get log by ID")
  @Transactional(readOnly = true)
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  public LogResource getLog(@PathVariable String projectKey, @PathVariable String logId,
      @AuthenticationPrincipal ReportPortalUser user) {
    return getLogHandler.getLog(logId, projectExtractor.extractMembershipDetails(user, projectKey),
        user
    );
  }

  /**
   * @deprecated Need to remove in version 6.0. This API significantly impacts database performance - high IO operations
   * on getting log record by UUID from production-like database amount.
   */
  @Deprecated(since = "5.8", forRemoval = true)
  @GetMapping(value = "/uuid/{logId}")
  @Operation(summary = "Get log by UUID (Will be removed in version 6.0)")
  @Transactional(readOnly = true)
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  public LogResource getLogByUuid(@PathVariable String projectKey, @PathVariable String logId,
      @AuthenticationPrincipal ReportPortalUser user) {
    return getLogHandler.getLog(logId, projectExtractor.extractMembershipDetails(user, projectKey),
        user
    );
  }

  @GetMapping(value = "/nested/{parentId}")
  @Operation(summary = "Get nested steps with logs for the parent Test Item")
  @Transactional(readOnly = true)
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  public Page<?> getNestedItems(@PathVariable String projectKey, @PathVariable Long parentId,
      @Parameter(required = false) @RequestParam Map<String, String> params,
      @FilterFor(Log.class) Filter filter, @SortFor(Log.class) Pageable pageable,
      @AuthenticationPrincipal ReportPortalUser user) {
    return getLogHandler.getNestedItems(parentId,
        projectExtractor.extractMembershipDetails(user, projectKey), params, filter, pageable
    );
  }

  @GetMapping(value = "/locations/{parentId}")
  @Operation(summary = "Get next or previous log in test item")
  @Transactional(readOnly = true)
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  public List<PagedLogResource> getErrorPage(@PathVariable String projectKey,
      @PathVariable Long parentId, @RequestParam Map<String, String> params,
      @FilterFor(Log.class) Filter filter, @SortFor(Log.class) Pageable pageable,
      @AuthenticationPrincipal ReportPortalUser user) {
    return getLogHandler.getLogsWithLocation(parentId,
        projectExtractor.extractMembershipDetails(user, projectKey), params, filter, pageable
    );
  }


  /**
   * Retrieves logs with their page locations filtered by search criteria.
   *
   * @param projectKey project key
   * @param parentId   parent item ID
   * @param params     additional parameters
   * @param filter     search filter
   * @param pageable   pagination settings
   * @param user       authenticated user
   * @return page of logs with their page locations
   */
  @GetMapping(value = "/locations/search/{parentId}")
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @Operation(summary = "Get logs with location by search filter")
  @Transactional(readOnly = true)
  public Page<PagedLogResource> getLogsWithLocationBySearch(@PathVariable String projectKey,
      @PathVariable Long parentId, @RequestParam Map<String, String> params,
      @FilterFor(Log.class) Filter filter, @SortFor(Log.class) Pageable pageable,
      @AuthenticationPrincipal ReportPortalUser user) {
    return getLogHandler.getLogsWithLocationBySearch(parentId,
        projectExtractor.extractMembershipDetails(user, projectKey), params, filter, pageable
    );
  }

  @PostMapping("search/{itemId}")
  @ResponseStatus(OK)
  @Operation(summary = "Search test items with similar error logs")
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  public Iterable<SearchLogRs> searchLogs(@PathVariable String projectKey,
      @RequestBody SearchLogRq request, @PathVariable Long itemId,
      @AuthenticationPrincipal ReportPortalUser user) {
    return searchLogService.search(itemId, request,
        projectExtractor.extractMembershipDetails(user, projectKey)
    );
  }

}
