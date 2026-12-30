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

package com.epam.reportportal.base.core.item.validator.parent;

import static com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule.expect;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.CHILD_START_TIME_EARLIER_THAN_PARENT;

import com.epam.reportportal.base.infrastructure.persistence.commons.Preconditions;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.reporting.StartTestItemRQ;
import java.time.temporal.ChronoUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class StartTimeConditionValidator implements ParentItemValidator, Ordered {

  @Override
  public void validate(StartTestItemRQ rq, TestItem parent) {
    if (rq.acceptsEarlyStart()) {
      if (rq.getStartTime().isBefore(parent.getStartTime())) {
        log.info("Item '{}' of launch '{}' starts {} ms before its parent '{}', it is stored with this time",
            rq.getUuid(), rq.getLaunchUuid(), ChronoUnit.MILLIS.between(rq.getStartTime(), parent.getStartTime()),
            parent.getUuid());
      }
      return;
    }
    expect(rq.getStartTime(), Preconditions.sameTimeOrLater(parent.getStartTime())).verify(
        CHILD_START_TIME_EARLIER_THAN_PARENT,
        rq.getStartTime(),
        parent.getStartTime(),
        parent.getItemId()
    );
  }

  @Override
  public int getOrder() {
    return 3;
  }
}
