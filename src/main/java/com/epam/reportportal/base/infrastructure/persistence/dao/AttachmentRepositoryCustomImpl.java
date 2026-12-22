/*
 * Copyright 2019 EPAM Systems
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

package com.epam.reportportal.base.infrastructure.persistence.dao;

import static com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JAttachment.ATTACHMENT;

import java.util.Collection;
import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jooq.Operator;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;

/**
 * Implements {@link AttachmentRepositoryCustom}.
 *
 * @author <a href="mailto:ivan_budayeu@epam.com">Ivan Budayeu</a>
 */
@Repository
@RequiredArgsConstructor
public class AttachmentRepositoryCustomImpl implements AttachmentRepositoryCustom {

  private final DSLContext dsl;

  @Override
  public int moveForDeletionByProjectId(Long projectId) {
    String condition = DSL.condition(Operator.AND, ATTACHMENT.PROJECT_ID.eq(projectId)).toString();
    return executeMoveQuery(condition);
  }

  @Override
  public int moveForDeletionByLaunchId(Long launchId) {
    String condition = DSL.condition(Operator.AND, ATTACHMENT.LAUNCH_ID.eq(launchId)).toString();
    return executeMoveQuery(condition);
  }

  @Override
  public int moveForDeletionByLaunchIds(Collection<Long> launchIds) {
    String condition = DSL.condition(Operator.AND, ATTACHMENT.LAUNCH_ID.in(launchIds)).toString();
    return executeMoveQuery(condition);
  }

  @Override
  public int moveForDeletionByItems(Collection<Long> itemIds) {
    String condition = DSL.condition(Operator.AND, ATTACHMENT.ITEM_ID.in(itemIds)).toString();
    return executeMoveQuery(condition);
  }

  @Override
  public int moveForDeletion(Long attachmentId) {
    String condition = DSL.condition(Operator.AND, ATTACHMENT.ID.eq(attachmentId)).toString();
    return executeMoveQuery(condition);
  }

  @Override
  public int moveForDeletion(Collection<Long> attachmentIds) {
    String condition = DSL.condition(Operator.AND, ATTACHMENT.ID.in(attachmentIds)).toString();
    return executeMoveQuery(condition);
  }

  private int executeMoveQuery(String condition) {
    return dsl.query(String.format(
        "WITH moved_rows AS (DELETE FROM attachment WHERE %s RETURNING id, file_id, thumbnail_id, creation_date) "
            + "INSERT INTO attachment_deletion (id, file_id, thumbnail_id, creation_attachment_date, deletion_date) "
            + "SELECT id, file_id, thumbnail_id, creation_date, NOW() FROM moved_rows;",
        condition
    )).execute();
  }
}
