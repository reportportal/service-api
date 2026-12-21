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

package com.epam.reportportal.base.ws.controller;

import static com.epam.reportportal.base.auth.permissions.Permissions.ALLOWED_TO_VIEW_PROJECT;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.GeneralCriteriaConstant.CRITERIA_ID;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestFolderCriteriaConstant.CRITERIA_TMS_TEST_FOLDER_TEST_CASE_REQUIREMENT;

import com.epam.reportportal.api.TestFoldersApi;
import com.epam.reportportal.api.model.SearchCriteriaRQ;
import com.epam.reportportal.api.model.TestFoldersPage;
import com.epam.reportportal.base.core.filter.SearchCriteriaService;
import com.epam.reportportal.base.core.tms.mapper.TmsTestFolderMapper;
import com.epam.reportportal.base.core.tms.service.TmsTestFolderService;
import com.epam.reportportal.base.infrastructure.persistence.commons.EntityUtils;
import com.epam.reportportal.base.infrastructure.persistence.commons.Preconditions;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterTarget;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.util.TmsRequirementFilterSupport;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestFolder;
import com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.util.OffsetRequest;
import com.epam.reportportal.base.util.OffsetUtils;
import com.epam.reportportal.base.util.ProjectExtractor;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RestController;

/**
 * Contract-first implementation of the test folders API.
 */
@RestController
@RequiredArgsConstructor
public class GeneratedTestFolderController implements TestFoldersApi {

  private final SearchCriteriaService searchCriteriaService;
  private final TmsTestFolderService tmsTestFolderService;
  private final TmsTestFolderMapper tmsTestFolderMapper;
  private final ProjectExtractor projectExtractor;

  @Override
  @Transactional(readOnly = true)
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  public ResponseEntity<TestFoldersPage> searchTestFolders(String projectKey, SearchCriteriaRQ searchCriteria) {
    var request = Objects.requireNonNullElseGet(searchCriteria, SearchCriteriaRQ::new);
    var projectId = projectExtractor
        .extractProjectDetailsAdmin(EntityUtils.normalizeId(projectKey))
        .getProjectId();

    var filter = (Filter) searchCriteriaService.createFilterBySearchCriteria(request, TmsTestFolder.class);
    var pageable = toPageable(request);

    var page = tmsTestFolderService.getFoldersByCriteria(projectId,
        TmsRequirementFilterSupport.withAnyRequirement(filter, CRITERIA_TMS_TEST_FOLDER_TEST_CASE_REQUIREMENT, null,
            null), pageable);

    var items = tmsTestFolderMapper.convertToApiModels(page.getContent());
    return ResponseEntity.ok(OffsetUtils.responseWithPageParameters(new TestFoldersPage().items(items), pageable,
        page.getPage().getTotalElements()));
  }

  private Pageable toPageable(SearchCriteriaRQ request) {
    var sortField = StringUtils.defaultIfBlank(request.getSort(), CRITERIA_ID);
    BusinessRule.expect(FilterTarget.findByClass(TmsTestFolder.class)
            .getCriteriaByFilter(sortField), Preconditions.IS_PRESENT)
        .verify(ErrorType.INCORRECT_SORTING_PARAMETERS, sortField);

    var sort = Sort.by(Objects.requireNonNullElse(request.getOrder(), Sort.Direction.ASC), sortField);
    if (!CRITERIA_ID.equals(sortField)) {
      sort = sort.and(Sort.by(CRITERIA_ID));
    }
    return OffsetRequest.of(request.getOffset(), request.getLimit(), sort);
  }
}
