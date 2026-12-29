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

package com.epam.reportportal.base.core.log;

import static com.epam.reportportal.base.util.ControllerUtils.findByFileName;
import static com.epam.reportportal.base.util.ControllerUtils.validateSaveRQ;

import com.epam.reportportal.base.infrastructure.persistence.commons.Predicates;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule;
import com.epam.reportportal.base.infrastructure.rules.commons.validation.Suppliers;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.reporting.SaveLogRQ;
import jakarta.validation.Validator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.apache.commons.collections4.MultiValuedMap;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * Multipart request with several logs. Checks every log, finds its file and passes all the correct logs to the handler
 * at once. A wrong log does not affect the others.
 */
@RequiredArgsConstructor
public class LogBatchRequest {

  private final Validator validator;
  private final CreateLogHandler createLogHandler;

  /**
   * Saves the logs.
   *
   * @param requests          logs of the request
   * @param uploadedFiles     files of the request
   * @param membershipDetails membership details
   * @return one result per log, in the order of the request
   */
  public List<CreateLogResult> save(SaveLogRQ[] requests,
      MultiValuedMap<String, MultipartFile> uploadedFiles, MembershipDetails membershipDetails) {
    CreateLogResult[] results = new CreateLogResult[requests.length];
    List<CreateLogEntry> entries = new ArrayList<>(requests.length);
    List<Integer> positions = new ArrayList<>(requests.length);
    for (int i = 0; i < requests.length; i++) {
      try {
        validateSaveRQ(validator, requests[i]);
        entries.add(new CreateLogEntry(requests[i], findFile(requests[i], uploadedFiles)));
        positions.add(i);
      } catch (RuntimeException e) {
        results[i] = CreateLogResult.failed(e);
      }
    }
    if (!entries.isEmpty()) {
      List<CreateLogResult> created = createLogHandler.createLogs(entries, membershipDetails);
      for (int i = 0; i < created.size(); i++) {
        results[positions.get(i)] = created.get(i);
      }
    }
    return Arrays.asList(results);
  }

  private MultipartFile findFile(SaveLogRQ request,
      MultiValuedMap<String, MultipartFile> uploadedFiles) {
    String filename = request.getFile() == null ? null : request.getFile().getName();
    if (StringUtils.isEmpty(filename)) {
      return null;
    }
    MultipartFile file = findByFileName(filename, uploadedFiles);
    BusinessRule.expect(file, Predicates.notNull())
        .verify(ErrorType.BINARY_DATA_CANNOT_BE_SAVED,
            Suppliers.formattedSupplier("There is no request part or file with name {}", filename));
    return file;
  }
}
