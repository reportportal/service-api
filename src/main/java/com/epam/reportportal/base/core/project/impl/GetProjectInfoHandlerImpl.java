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

package com.epam.reportportal.base.core.project.impl;

import com.epam.reportportal.base.core.project.GetProjectInfoHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Queryable;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.model.project.ProjectInfoResource;
import com.epam.reportportal.base.ws.converter.PagedResourcesAssembler;
import com.epam.reportportal.base.ws.converter.converters.ProjectSettingsConverter;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

/**
 * Assembles project info for the projects list.
 *
 * @author Pavel Bortnik
 */
@Service
@RequiredArgsConstructor
public class GetProjectInfoHandlerImpl implements GetProjectInfoHandler {

  private final ProjectRepository projectRepository;

  @Override
  public com.epam.reportportal.base.model.Page<ProjectInfoResource> getAllProjectsInfo(
      Queryable filter, Pageable pageable) {
    return PagedResourcesAssembler.pageConverter(ProjectSettingsConverter.TO_PROJECT_INFO_RESOURCE)
        .apply(projectRepository.findProjectInfoByFilter(filter, pageable));
  }

}
