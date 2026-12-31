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

package com.epam.reportportal.base.core.log;

import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.reporting.EntryCreatedAsyncRS;
import com.epam.reportportal.base.reporting.SaveLogRQ;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.springframework.web.multipart.MultipartFile;

public interface CreateLogHandler {

  /**
   * Creates a new Log
   *
   * @param createLogRQ       Log details
   * @param file              file with log
   * @param membershipDetails Membership details
   * @return EntryCreatedRS
   */
  @Nonnull
  EntryCreatedAsyncRS createLog(@Nonnull SaveLogRQ createLogRQ, @Nullable MultipartFile file,
      @Nullable MembershipDetails membershipDetails);

  /**
   * Creates several logs. A log that cannot be created does not affect the others.
   *
   * @param entries           Logs with their files
   * @param membershipDetails Membership details
   * @return one result per entry, in the order of the entries
   */
  @Nonnull
  default List<CreateLogResult> createLogs(@Nonnull List<CreateLogEntry> entries,
      @Nullable MembershipDetails membershipDetails) {
    return entries.stream().map(entry -> {
      try {
        return CreateLogResult.accepted(
            createLog(entry.request(), entry.file(), membershipDetails).getId());
      } catch (RuntimeException e) {
        return CreateLogResult.failed(e);
      }
    }).toList();
  }
}
