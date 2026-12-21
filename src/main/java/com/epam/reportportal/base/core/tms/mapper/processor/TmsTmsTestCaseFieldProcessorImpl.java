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

package com.epam.reportportal.base.core.tms.mapper.processor;

import com.epam.reportportal.base.core.events.domain.tms.TestCaseFieldChangedEvent;
import com.epam.reportportal.base.core.events.domain.tms.TmsTestCaseHistoryOfActionsField;
import com.epam.reportportal.base.infrastructure.persistence.entity.activity.ActivityAction;
import com.epam.reportportal.base.infrastructure.persistence.entity.activity.EventAction;
import com.epam.reportportal.base.model.activity.TestCaseActivityResource;
import java.util.Collection;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.ObjectUtils;

public class TmsTmsTestCaseFieldProcessorImpl implements TmsTestCaseFieldProcessor {

  private final TmsTestCaseHistoryOfActionsField field;
  private final Function<TestCaseActivityResource, Object> valueExtractor;
  private final ActivityAction createAction;
  private final ActivityAction updateAction;
  private final ActivityAction deleteAction;

  public TmsTmsTestCaseFieldProcessorImpl(
      TmsTestCaseHistoryOfActionsField field,
      Function<TestCaseActivityResource, Object> valueExtractor,
      ActivityAction createAction,
      ActivityAction updateAction,
      ActivityAction deleteAction) {
    this.field = field;
    this.valueExtractor = valueExtractor;
    this.createAction = createAction;
    this.updateAction = updateAction;
    this.deleteAction = deleteAction;
  }

  @Override
  public Optional<TestCaseFieldChangedEvent> process(TestCaseActivityResource before, TestCaseActivityResource after) {
    Object beforeValue = valueExtractor.apply(before);
    Object afterValue = valueExtractor.apply(after);

    boolean isBeforeEmpty = ObjectUtils.isEmpty(beforeValue);
    boolean isAfterEmpty = ObjectUtils.isEmpty(afterValue);

    if ((isBeforeEmpty && isAfterEmpty) || areValuesEqual(beforeValue, afterValue)) {
      return Optional.empty();
    }

    if (isBeforeEmpty) {
      return buildEvent(after, EventAction.CREATE, ObjectUtils.firstNonNull(createAction, updateAction), beforeValue,
          afterValue);
    }
    if (isAfterEmpty) {
      return buildEvent(after, EventAction.DELETE, ObjectUtils.firstNonNull(deleteAction, updateAction), beforeValue,
          afterValue);
    }
    return buildEvent(after, EventAction.UPDATE, updateAction, beforeValue, afterValue);
  }

  private Optional<TestCaseFieldChangedEvent> buildEvent(TestCaseActivityResource after, EventAction eventAction,
      ActivityAction activityAction, Object beforeValue, Object afterValue) {
    return Optional.ofNullable(activityAction)
        .map(action -> new TestCaseFieldChangedEvent(
            after,
            field.getValue(),
            eventAction,
            action,
            beforeValue,
            afterValue,
            null, null, null
        ));
  }

  private boolean areValuesEqual(Object beforeValue, Object afterValue) {
    if (beforeValue instanceof Collection<?> beforeCol && afterValue instanceof Collection<?> afterCol) {
      return CollectionUtils.isEqualCollection(beforeCol, afterCol);
    }
    return Objects.equals(beforeValue, afterValue);
  }
}
