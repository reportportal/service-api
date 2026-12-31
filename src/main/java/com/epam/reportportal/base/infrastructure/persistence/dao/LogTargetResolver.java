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

package com.epam.reportportal.base.infrastructure.persistence.dao;

import com.epam.reportportal.base.infrastructure.persistence.dao.util.SqlStates;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.springframework.stereotype.Repository;

/**
 * Finds what a reported log belongs to: the test item (if any) and its launch. Reads only the needed columns, one
 * statement for all the logs of a batch, and does not depend on an open persistence context.
 */
@Repository
@RequiredArgsConstructor
public class LogTargetResolver {

  private final DSLContext dsl;

  /**
   * Owner of a log.
   *
   * @param itemId     ID of the test item, {@code null} for a launch log
   * @param launchId   ID of the launch, {@code null} if the launch of the item cannot be found
   * @param launchUuid UUID of the launch
   * @param projectId  ID of the project of the launch
   */
  public record LogTarget(Long itemId, Long launchId, String launchUuid, Long projectId) {

  }

  /**
   * Finds test items by UUID together with their launches. The launch of a retry is the launch of the item it is a
   * retry of; the launch of an item without a launch reference is the launch of its parent.
   *
   * @param itemUuids UUIDs of test items
   * @return found targets
   */
  public LogTargets findItems(Collection<String> itemUuids) {
    return find(itemUuids, uuids -> fetch("""
        SELECT ti.uuid AS key, ti.item_id, l.id AS launch_id, l.uuid AS launch_uuid, l.project_id
        FROM test_item ti
        JOIN test_item base ON base.item_id = COALESCE(ti.retry_of, ti.item_id)
        LEFT JOIN test_item parent ON parent.item_id = base.parent_id AND base.launch_id IS NULL
        LEFT JOIN launch l ON l.id = COALESCE(base.launch_id, parent.launch_id)
        WHERE ti.uuid = ANY(?::varchar[])
        """, uuids));
  }

  /**
   * Finds launches by UUID.
   *
   * @param launchUuids UUIDs of launches
   * @return found targets
   */
  public LogTargets findLaunches(Collection<String> launchUuids) {
    return find(launchUuids, uuids -> fetch("""
        SELECT l.uuid AS key, NULL::bigint AS item_id, l.id AS launch_id, l.uuid AS launch_uuid, l.project_id
        FROM launch l
        WHERE l.uuid = ANY(?::varchar[])
        """, uuids));
  }

  private Map<String, LogTarget> fetch(String sql, Collection<String> uuids) {
    return dsl.fetch(sql, (Object) uuids.toArray(String[]::new))
        .intoMap(row -> row.get("key", String.class), this::toTarget);
  }

  private LogTarget toTarget(Record row) {
    return new LogTarget(row.get("item_id", Long.class), row.get("launch_id", Long.class),
        row.get("launch_uuid", String.class), row.get("project_id", Long.class));
  }

  /**
   * A UUID the database cannot even compare (for example with a NUL character) must fail only the logs that use it, so
   * such a batch is looked up again one UUID at a time.
   */
  private LogTargets find(Collection<String> requested,
      Function<Collection<String>, Map<String, LogTarget>> query) {
    List<String> uuids = requested.stream().filter(Objects::nonNull).distinct().toList();
    Map<String, LogTarget> found = new HashMap<>();
    Map<String, RuntimeException> failed = new HashMap<>();
    if (uuids.isEmpty()) {
      return new LogTargets(found, failed);
    }
    try {
      found.putAll(query.apply(uuids));
    } catch (RuntimeException e) {
      if (uuids.size() == 1 || !SqlStates.isDataError(e)) {
        uuids.forEach(uuid -> failed.put(uuid, e));
      } else {
        uuids.forEach(uuid -> {
          try {
            found.putAll(query.apply(List.of(uuid)));
          } catch (RuntimeException single) {
            failed.put(uuid, single);
          }
        });
      }
    }
    return new LogTargets(found, failed);
  }

  /**
   * Result of a lookup.
   */
  @RequiredArgsConstructor
  public static final class LogTargets {

    private final Map<String, LogTarget> found;
    private final Map<String, RuntimeException> failed;

    /**
     * Returns the target with the UUID.
     *
     * @param uuid UUID, can be {@code null}
     * @return the target, empty if it does not exist
     * @throws RuntimeException if the lookup of this UUID failed
     */
    public Optional<LogTarget> get(String uuid) {
      RuntimeException failure = failed.get(uuid);
      if (failure != null) {
        throw failure;
      }
      return Optional.ofNullable(found.get(uuid));
    }

    /**
     * Checks that the lookup worked and there is no such target.
     *
     * @param uuid UUID, can be {@code null}
     * @return {@code true} if the target does not exist
     */
    public boolean isMissing(String uuid) {
      return !found.containsKey(uuid) && !failed.containsKey(uuid);
    }
  }
}
