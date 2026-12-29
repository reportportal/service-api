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

package com.epam.reportportal.base.reporting.async.handler;

import com.epam.reportportal.base.reporting.StartTestItemRQ;

/**
 * Start request read from the queue. The client already has its answer, so an item that starts before its parent or its
 * launch is stored with the time it was sent with: a rejection would only lose the item and everything below it.
 */
class AsyncStartTestItemRQ extends StartTestItemRQ {

  @Override
  public boolean acceptsEarlyStart() {
    return true;
  }
}
