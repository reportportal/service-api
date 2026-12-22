package com.epam.reportportal.base.infrastructure.persistence.dao.tms;

import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseExecution;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestFolder;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.springframework.stereotype.Repository;

/**
 * PostgreSQL bulk writes for a manual launch. Array parameters keep the number of binds independent
 * of the number of items (including nested steps) in a partition.
 */
@Repository
@RequiredArgsConstructor
public class TmsTestCaseExecutionBulkRepository {

  private final DSLContext dsl;

  /**
   * Library metadata plus the launch's suite snapshot, if this folder has already been added.
   */
  public record Folder(TmsTestFolder source, Long parentId, TestItem existingSuite) {

  }

  /**
   * Text scenarios have a nested item but no source step ID.
   */
  public record Step(TestItem item, Long sourceId) {

  }

  /**
   * Loads only the requested folders and their ancestors, including existing suite paths.
   */
  public Map<Long, Folder> findFolders(long projectId, long launchId, Collection<Long> folderIds) {
    // UNION terminates even if the library contains a cycle or several leaves share an ancestor.
    return dsl.fetch("""
            WITH RECURSIVE folders AS (
              SELECT id, parent_id FROM tms_test_folder WHERE project_id = ? AND id = ANY(?::bigint[])
              UNION
              SELECT f.id, f.parent_id FROM folders child
              JOIN tms_test_folder f ON f.id = child.parent_id WHERE f.project_id = ?
            )
            SELECT f.id, f.name, f.description, f.parent_id, ti.item_id, ti.name AS item_name,
                   ti.path::text AS path, ti.has_children
            FROM folders tree JOIN tms_test_folder f ON f.id = tree.id
            LEFT JOIN tms_test_folder_test_item link ON link.test_folder_id = f.id AND link.launch_id = ?
            LEFT JOIN test_item ti ON ti.item_id = link.test_item_id AND ti.launch_id = link.launch_id
            """, projectId, folderIds.toArray(Long[]::new), projectId, launchId)
        .intoMap(row -> row.get("id", Long.class), row -> {
          var folder = new TmsTestFolder();
          folder.setId(row.get("id", Long.class));
          folder.setName(row.get("name", String.class));
          folder.setDescription(row.get("description", String.class));
          var itemId = row.get("item_id", Long.class);
          TestItem suite = null;
          if (itemId != null) {
            suite = new TestItem(itemId);
            suite.setName(row.get("item_name", String.class));
            suite.setPath(row.get("path", String.class));
            suite.setHasChildren(Boolean.TRUE.equals(row.get("has_children", Boolean.class)));
          }
          return new Folder(folder, row.get("parent_id", Long.class), suite);
        });
  }

  /**
   * Assign IDs before inserting so every ltree path can be written with its item.
   */
  public List<Long> nextItemIds(int count) {
    return dsl.fetch("""
        SELECT nextval('test_item_item_id_seq') FROM generate_series(1, ?)
        """, count).getValues(0, Long.class);
  }

  /**
   * Updates existing suites that are receiving their first child.
   */
  public void markHavingChildren(Collection<Long> itemIds) {
    if (!itemIds.isEmpty()) {
      dsl.execute("""
          UPDATE test_item SET has_children = true, last_modified = statement_timestamp() AT TIME ZONE 'UTC'
          WHERE item_id = ANY(?::bigint[])
          """, (Object) itemIds.toArray(Long[]::new));
    }
  }

  /**
   * Only the top-level STEP represents a test case; nested steps and suites start with INFO.
   */
  public void insertItems(long launchId, List<TestItem> items) {
    dsl.execute("""
            WITH inserted AS (
              INSERT INTO test_item (item_id, uuid, name, description, type, parent_id, path, launch_id,
                                     test_case_id, test_case_hash, has_stats, has_children, start_time, last_modified)
              SELECT id, uuid, name, description, kind::test_item_type_enum, parent_id, path::ltree, ?,
                     case_id, hash, stats, children, started::timestamptz AT TIME ZONE 'UTC',
                     statement_timestamp() AT TIME ZONE 'UTC'
              FROM unnest(?::bigint[], ?::text[], ?::text[], ?::text[], ?::text[], ?::bigint[],
                          ?::text[], ?::text[], ?::int[], ?::boolean[], ?::boolean[], ?::text[])
                AS i(id, uuid, name, description, kind, parent_id, path, case_id, hash, stats, children, started)
              RETURNING item_id, type, has_stats
            )
            INSERT INTO test_item_results (result_id, status)
            SELECT item_id, CASE WHEN type = 'STEP' AND has_stats THEN 'TO_RUN' ELSE 'INFO' END::status_enum
            FROM inserted
            """, launchId,
        items.stream().map(TestItem::getItemId).toArray(Long[]::new),
        items.stream().map(TestItem::getUuid).toArray(String[]::new),
        items.stream().map(TestItem::getName).toArray(String[]::new),
        items.stream().map(TestItem::getDescription).toArray(String[]::new),
        items.stream().map(item -> item.getType().name()).toArray(String[]::new),
        items.stream().map(TestItem::getParentId).toArray(Long[]::new),
        items.stream().map(TestItem::getPath).toArray(String[]::new),
        items.stream().map(TestItem::getTestCaseId).toArray(String[]::new),
        items.stream().map(TestItem::getTestCaseHash).toArray(Integer[]::new),
        items.stream().map(TestItem::isHasStats).toArray(Boolean[]::new),
        items.stream().map(TestItem::isHasChildren).toArray(Boolean[]::new),
        items.stream().map(item -> item.getStartTime().toString()).toArray(String[]::new));
  }

  /**
   * Stores the launch-specific folder metadata for newly created suites.
   */
  public void insertFolderLinks(long launchId, Map<Long, TestItem> suites) {
    if (!suites.isEmpty()) {
      dsl.execute("""
              INSERT INTO tms_test_folder_test_item (launch_id, test_folder_id, test_item_id, name, description)
              SELECT ?, folder_id, item_id, name, description
              FROM unnest(?::bigint[], ?::bigint[], ?::text[], ?::text[]) AS s(folder_id, item_id, name, description)
              """, launchId, suites.keySet().toArray(Long[]::new),
          suites.values().stream().map(TestItem::getItemId).toArray(Long[]::new),
          suites.values().stream().map(TestItem::getName).toArray(String[]::new),
          suites.values().stream().map(TestItem::getDescription).toArray(String[]::new));
    }
  }

  /**
   * Writes immutable case snapshots, their tags and the links to nested steps in one statement.
   */
  public void insertExecutions(long launchId, List<TmsTestCaseExecution> executions,
      List<Step> steps) {
    // Correlate by parent item, never by the unspecified order of RETURNING rows.
    dsl.execute("""
            WITH inserted AS (
              INSERT INTO tms_test_case_execution (launch_id, test_item_id, test_case_id, test_case_version_id,
                                                   name, priority, display_id, test_case_snapshot)
              SELECT ?, item_id, case_id, version_id, name, priority, display_id, snapshot::jsonb
              FROM unnest(?::bigint[], ?::bigint[], ?::bigint[], ?::text[], ?::text[], ?::text[], ?::text[])
                AS e(item_id, case_id, version_id, name, priority, display_id, snapshot)
              RETURNING id, test_item_id, test_case_snapshot
            ), tags AS (
              INSERT INTO item_attribute (item_id, key, value, system)
              SELECT test_item_id, 'tag', attr->>'key', false
              FROM inserted CROSS JOIN LATERAL jsonb_array_elements(test_case_snapshot->'attributes') attr
            )
            INSERT INTO tms_step_execution (launch_id, test_case_execution_id, test_item_id, tms_step_id)
            SELECT ?, e.id, s.item_id, s.source_id
            FROM unnest(?::bigint[], ?::bigint[], ?::bigint[]) AS s(parent_id, item_id, source_id)
            JOIN inserted e ON e.test_item_id = s.parent_id
            """, launchId,
        executions.stream().map(e -> e.getTestItem().getItemId()).toArray(Long[]::new),
        executions.stream().map(TmsTestCaseExecution::getTestCaseId).toArray(Long[]::new),
        executions.stream().map(TmsTestCaseExecution::getTestCaseVersionId).toArray(Long[]::new),
        executions.stream().map(TmsTestCaseExecution::getName).toArray(String[]::new),
        executions.stream().map(TmsTestCaseExecution::getPriority).toArray(String[]::new),
        executions.stream().map(TmsTestCaseExecution::getDisplayId).toArray(String[]::new),
        executions.stream().map(TmsTestCaseExecution::getTestCaseSnapshot).toArray(String[]::new),
        launchId, steps.stream().map(s -> s.item().getParentId()).toArray(Long[]::new),
        steps.stream().map(s -> s.item().getItemId()).toArray(Long[]::new),
        steps.stream().map(Step::sourceId).toArray(Long[]::new));
  }
}
