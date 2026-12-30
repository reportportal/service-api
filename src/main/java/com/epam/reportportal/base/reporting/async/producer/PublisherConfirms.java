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

package com.epam.reportportal.base.reporting.async.producer;

import static com.epam.reportportal.base.reporting.async.config.RabbitManagementConfiguration.REPLY_TIMEOUT_MS;

import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.async.config.RequestType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitOperations;

/**
 * Waits for RabbitMQ publisher confirms of reporting messages.
 */
final class PublisherConfirms {

  private static final Logger LOGGER = LoggerFactory.getLogger(PublisherConfirms.class);

  private PublisherConfirms() {
  }

  /**
   * Waits for the broker to confirm the messages published in the current {@code invoke} scope.
   * A timeout is already raised as an exception by {@link RabbitOperations#waitForConfirms(long)};
   * a negative acknowledgement only makes it return {@code false}, which is turned into an error
   * here, so that a message the broker refused is not reported to the client as accepted.
   *
   * @param operations  operations of the current {@code invoke} scope
   * @param requestType type of the published reporting request
   * @param uuid        uuid of the reported entity
   */
  static void waitForConfirms(RabbitOperations operations, RequestType requestType, String uuid) {
    if (!operations.waitForConfirms(REPLY_TIMEOUT_MS)) {
      throw rejectedMessage(requestType, uuid);
    }
  }

  /**
   * Error for a message the broker refused.
   */
  static ReportPortalException rejectedMessage(RequestType requestType, String uuid) {
    String details = rejectedMessageDetails(requestType, uuid);
    LOGGER.error(details);
    return new ReportPortalException(ErrorType.UNCLASSIFIED_REPORT_PORTAL_ERROR, details);
  }

  /**
   * What happened to a message the broker refused, for the client and for the log: which request,
   * for which entity, and that it was not saved.
   */
  static String rejectedMessageDetails(RequestType requestType, String uuid) {
    return String.format(
        "The message broker rejected (nack) the %s request for '%s', so it was not saved. "
            + "Retry the request.", requestType, uuid);
  }
}
