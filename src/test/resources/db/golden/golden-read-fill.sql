-- Deterministic data set for ReadEndpointsGoldenTest: explicit ids, fixed dates, no ties in the start time.
-- Covers: custom defect types, attributes without a key, retries, nested steps, tickets, patterns, clusters,
-- launches without an owner, launches and items without statistics, an item without a result row.
-- Collation: logins golden1@... and golden10@... sort differently under C and under the macOS en_US.UTF-8 collation
-- ('@' against a digit). No recorded request sorts by login; one that does would pass or fail by where it runs.

INSERT INTO organization (id, created_at, updated_at, name, organization_type, slug)
VALUES (9001, '2020-01-01', '2020-01-01', 'Golden organization', 'INTERNAL', 'golden-organization');

INSERT INTO project (id, name, key, slug, created_at, updated_at, organization_id)
VALUES (9001, 'golden', 'golden', 'golden', '2020-01-01', '2020-01-01', 9001),
       (9002, 'golden-empty', 'golden-empty', 'golden-empty', '2020-01-01', '2020-01-01', 9001);

INSERT INTO users (id, login, password, email, role, type, full_name, expired, metadata, uuid, active, created_at, updated_at)
SELECT 9000 + n,
       'golden' || n || '@example.com',
       '3fde6bb0541387e4ebdadf7c2ff31123',
       'golden' || n || '@example.com',
       CASE WHEN n = 1 THEN 'ADMINISTRATOR' ELSE 'USER' END,
       'INTERNAL',
       'Golden User ' || n,
       FALSE,
       '{"metadata": {"last_login": "1551187023768"}}',
       ('00000000-0000-0000-0000-0000000090' || lpad(n::text, 2, '0'))::uuid,
       TRUE,
       '2020-01-01',
       '2020-01-01'
FROM generate_series(1, 12) n;

INSERT INTO organization_user (user_id, organization_id, organization_role, assigned_at)
SELECT 9000 + n, 9001, (CASE WHEN n = 3 THEN 'MANAGER' ELSE 'MEMBER' END)::organization_role_enum, '2020-01-01'
FROM generate_series(2, 12) n;

INSERT INTO project_user (user_id, project_id, project_role)
SELECT 9000 + n, 9001, (CASE WHEN n % 2 = 0 THEN 'EDITOR' ELSE 'VIEWER' END)::project_role_enum
FROM generate_series(2, 11) n;

INSERT INTO log_type (project_id, name, level, is_filterable, is_system)
SELECT p.id, t.name, t.level, true, true
FROM (VALUES (9001), (9002)) p(id),
     (VALUES ('trace', 5000), ('debug', 10000), ('info', 20000), ('warn', 30000), ('error', 40000), ('fatal', 50000),
             ('unknown', 60000)) t(name, level)
ON CONFLICT DO NOTHING;

-- issue types: 1 ti001, 2 ab001, 3 pb001, 4 nd001, 5 si001 and one custom product bug
INSERT INTO issue_type (id, issue_group_id, locator, issue_name, abbreviation, hex_color)
VALUES (9001, (SELECT issue_group_id FROM issue_type WHERE locator = 'pb001'), 'pb_golden', 'Golden bug', 'GB', '#123456');

INSERT INTO issue_type_project (project_id, issue_type_id)
SELECT p.id, t.id
FROM (VALUES (9001), (9002)) p(id),
     issue_type t
WHERE t.locator IN ('ti001', 'ab001', 'pb001', 'nd001', 'si001', 'pb_golden');

INSERT INTO statistics_field (name)
VALUES ('statistics$executions$total'),
       ('statistics$executions$passed'),
       ('statistics$executions$failed'),
       ('statistics$executions$skipped'),
       ('statistics$defects$to_investigate$total'),
       ('statistics$defects$to_investigate$ti001'),
       ('statistics$defects$product_bug$total'),
       ('statistics$defects$product_bug$pb001'),
       ('statistics$defects$product_bug$pb_golden')
ON CONFLICT DO NOTHING;

-- 30 launches, one per hour; the last two belong to the other project
INSERT INTO launch (id, uuid, project_id, user_id, name, description, start_time, end_time, number, last_modified, mode,
                    status, has_retries, rerun, approximate_duration, launch_type)
SELECT 9000 + k,
       'golden-launch-' || k,
       CASE WHEN k > 28 THEN 9002 ELSE 9001 END,
       CASE k % 5 WHEN 0 THEN NULL WHEN 1 THEN 9002 WHEN 2 THEN 9003 ELSE 9004 END,
       (ARRAY ['alpha', 'beta', 'an Alpha suite', 'gamma'])[k % 4 + 1],
       CASE WHEN k % 3 = 0 THEN NULL ELSE 'description ' || k END,
       timestamp '2020-02-01' + k * interval '1 hour',
       CASE WHEN k % 5 = 4 THEN NULL ELSE timestamp '2020-02-01 00:30' + k * interval '1 hour' END,
       k / 4 + 1,
       timestamp '2020-02-01 00:31' + k * interval '1 hour',
       (CASE WHEN k % 9 = 0 THEN 'DEBUG' ELSE 'DEFAULT' END)::launch_mode_enum,
       (ARRAY ['PASSED', 'FAILED', 'STOPPED', 'FAILED', 'IN_PROGRESS'])[k % 5 + 1]::status_enum,
       k % 6 = 0,
       FALSE,
       k,
       'AUTOMATION'
FROM generate_series(1, 30) k;

INSERT INTO launch_attribute (key, value, launch_id, system)
SELECT 'build', 'b' || k % 4, 9000 + k, FALSE FROM generate_series(1, 30) k
UNION ALL
SELECT 'env', CASE WHEN k % 2 = 0 THEN 'qa' ELSE 'dev' END, 9000 + k, FALSE FROM generate_series(1, 30) k WHERE k % 7 <> 0
UNION ALL
SELECT NULL, 'smoke', 9000 + k, FALSE FROM generate_series(1, 30) k WHERE k % 3 = 0
UNION ALL
SELECT 'agent', 'golden', 9000 + k, TRUE FROM generate_series(1, 30) k;

-- every sixth launch has no statistics; the custom defect type exists only for some launches
INSERT INTO launch_statistics (s_counter, launch_id, statistics_field_id)
SELECT v.cnt, 9000 + k, f.sf_id
FROM generate_series(1, 30) k
         CROSS JOIN LATERAL (VALUES ('statistics$executions$total', 10 + k % 7),
                                    ('statistics$executions$passed', 5 + k % 3),
                                    ('statistics$executions$failed', CASE WHEN k % 4 = 0 THEN NULL ELSE k % 5 END),
                                    ('statistics$executions$skipped', CASE WHEN k % 2 = 0 THEN NULL ELSE 0 END),
                                    ('statistics$defects$to_investigate$total', k % 3),
                                    ('statistics$defects$to_investigate$ti001', k % 3),
                                    ('statistics$defects$product_bug$total', CASE WHEN k % 8 = 1 THEN 4 END),
                                    ('statistics$defects$product_bug$pb_golden', CASE WHEN k % 8 = 1 THEN 4 END)) v(name, cnt)
         JOIN statistics_field f ON f.name = v.name
WHERE k % 6 <> 0
  AND v.cnt IS NOT NULL;

-- items: id = 1000000 + launch * 1000 + n; n: 1 suite, 2-3 tests, 11-22 steps, 40-41 retries of 13, 50-53 nested steps
CREATE TEMPORARY TABLE golden_item ON COMMIT DROP AS
SELECT k, n,
       1000000 + k * 1000 + n                                                    AS id,
       CASE
           WHEN n = 1 THEN NULL
           WHEN n IN (2, 3) THEN 1
           WHEN n BETWEEN 11 AND 16 THEN 2
           WHEN n BETWEEN 17 AND 22 THEN 3
           WHEN n IN (40, 41) THEN 13
           WHEN n IN (50, 51) THEN 11
           WHEN n = 52 THEN 50
           WHEN n = 53 THEN 40
           END                                                                   AS parent,
       CASE
           WHEN n = 1 THEN '1'
           WHEN n IN (2, 3) THEN '1.' || n
           WHEN n BETWEEN 11 AND 16 THEN '1.2.' || n
           WHEN n BETWEEN 17 AND 22 THEN '1.3.' || n
           WHEN n IN (40, 41) THEN '1.2.13.' || n
           WHEN n IN (50, 51) THEN '1.2.11.' || n
           WHEN n = 52 THEN '1.2.11.50.52'
           WHEN n = 53 THEN '1.2.13.40.53'
           END                                                                   AS local_path,
       CASE
           WHEN n = 1 THEN 'SUITE'
           WHEN n IN (2, 3) THEN 'TEST'
           WHEN n IN (17) THEN 'BEFORE_METHOD'
           ELSE 'STEP' END                                                       AS type,
       (ARRAY ['PASSED', 'FAILED', 'SKIPPED', 'PASSED', 'FAILED', 'IN_PROGRESS', 'INTERRUPTED'])[(k + n) % 7 + 1] AS status
FROM generate_series(1, 30) k,
     (SELECT generate_series(1, 3) UNION ALL SELECT generate_series(11, 22) UNION ALL SELECT generate_series(40, 41)
      UNION ALL SELECT generate_series(50, 53)) s(n);

INSERT INTO test_item (item_id, uuid, name, code_ref, type, start_time, description, last_modified, path, unique_id,
                       test_case_id, test_case_hash, has_children, has_retries, has_stats, parent_id, retry_of, launch_id)
SELECT id,
       'golden-item-' || id,
       CASE type WHEN 'SUITE' THEN 'suite' WHEN 'TEST' THEN 'test ' || n ELSE 'Step ' || n || CASE WHEN n % 2 = 0 THEN ' login' ELSE '' END END,
       'com.golden.' || n,
       type::test_item_type_enum,
       timestamp '2020-02-01' + k * interval '1 hour' + n * interval '7 second' + (n % 3) * interval '1 minute',
       CASE WHEN n % 4 = 0 THEN 'item description ' || n END,
       timestamp '2020-02-01',
       (SELECT string_agg((1000000 + k * 1000 + p::int)::text, '.' ORDER BY ord)
        FROM unnest(string_to_array(local_path, '.')) WITH ORDINALITY u(p, ord))::ltree,
       'auto:golden' || CASE WHEN n = 40 OR n = 41 THEN 13 ELSE n END,
       'case' || CASE WHEN n = 40 OR n = 41 THEN 13 ELSE n END,
       CASE WHEN n = 21 AND k = 5 THEN 78021 WHEN n = 40 OR n = 41 THEN 77013 ELSE 77000 + n END,
       n IN (1, 2, 3, 11, 50),
       n = 13,
       n < 50,
       1000000 + k * 1000 + parent,
       CASE WHEN n IN (40, 41) THEN 1000000 + k * 1000 + 13 END,
       CASE WHEN n IN (40, 41, 53) THEN NULL ELSE 9000 + k END
FROM golden_item
ORDER BY n, k;

-- step 21 of launch 5 has no result row; it has its own test case, the history of such an item is not supported
INSERT INTO test_item_results (result_id, status, end_time, duration)
SELECT id, status::status_enum, CASE WHEN status <> 'IN_PROGRESS' THEN timestamp '2020-02-02' + id * interval '1 second' END,
       CASE WHEN status <> 'IN_PROGRESS' THEN (n % 5) + 0.25 END
FROM golden_item
WHERE NOT (n = 21 AND k = 5);

INSERT INTO item_attribute (key, value, item_id, system)
SELECT 'feature', 'f' || n % 3, id, FALSE FROM golden_item WHERE n < 50
UNION ALL
SELECT NULL, 'nokey' || n % 2, id, FALSE FROM golden_item WHERE n % 3 = 0
UNION ALL
SELECT '', 'emptykey', id, FALSE FROM golden_item WHERE n % 5 = 1
UNION ALL
SELECT 'hidden', 'system', id, TRUE FROM golden_item WHERE n % 4 = 0;

INSERT INTO parameter (item_id, key, value)
SELECT id, 'p' || p, 'v' || n || p FROM golden_item, generate_series(1, 2) p WHERE n BETWEEN 11 AND 22 AND n % 2 = 0
UNION ALL
SELECT id, 'param' || p, 'value' || p FROM golden_item, generate_series(1, 20) p WHERE n = 15;

INSERT INTO statistics (s_counter, item_id, statistics_field_id)
SELECT v.cnt, id, f.sf_id
FROM golden_item
         CROSS JOIN LATERAL (VALUES ('statistics$executions$total', CASE WHEN n < 4 THEN 10 + k % 5 ELSE 1 END),
                                    ('statistics$executions$passed', CASE WHEN n < 4 THEN 3 WHEN status = 'PASSED' THEN 1 END),
                                    ('statistics$executions$failed', CASE WHEN n < 4 THEN n + k % 2 WHEN status = 'FAILED' THEN 1 END),
                                    ('statistics$defects$to_investigate$total', CASE WHEN status = 'FAILED' AND n % 2 = 0 THEN 1 END),
                                    ('statistics$defects$to_investigate$ti001', CASE WHEN status = 'FAILED' AND n % 2 = 0 THEN 1 END),
                                    ('statistics$defects$product_bug$total', CASE WHEN status = 'FAILED' AND n % 2 = 1 THEN 1 END),
                                    ('statistics$defects$product_bug$pb_golden', CASE WHEN status = 'FAILED' AND n % 2 = 1 THEN 1 END)) v(name, cnt)
         JOIN statistics_field f ON f.name = v.name
WHERE n < 40
  AND n <> 19
  AND v.cnt IS NOT NULL;

INSERT INTO issue (issue_id, issue_type, issue_description, auto_analyzed, ignore_analyzer)
SELECT id,
       CASE WHEN n % 2 = 0 THEN (SELECT t.id FROM issue_type t WHERE locator = 'ti001') ELSE 9001 END,
       CASE WHEN n % 3 = 0 THEN 'issue ' || n END,
       n % 4 = 1,
       n % 5 = 0
FROM golden_item
WHERE status = 'FAILED'
  AND n BETWEEN 11 AND 22
  AND EXISTS (SELECT 1 FROM test_item_results r WHERE r.result_id = id);

INSERT INTO ticket (id, ticket_id, submitter, submit_date, bts_url, bts_project, url, plugin_name)
SELECT 9000 + t, 'GOLD-' || t, 'golden2@example.com', '2020-02-03', 'https://bts.example.com', 'GOLD',
       'https://bts.example.com/GOLD-' || t, CASE WHEN t = 1 THEN 'jira' END
FROM generate_series(1, 3) t;

INSERT INTO issue_ticket (issue_id, ticket_id)
SELECT i.issue_id, 9000 + t
FROM issue i
         JOIN golden_item g ON g.id = i.issue_id,
     generate_series(1, 3) t
WHERE (g.n % 4 = 0 AND t < 3)
   OR (g.n % 4 = 1 AND t = 3);

INSERT INTO pattern_template (id, name, value, type, enabled, project_id)
VALUES (9001, 'golden pattern one', 'one', 'STRING', TRUE, 9001),
       (9002, 'golden pattern two', 'two', 'REGEX', TRUE, 9001);

INSERT INTO pattern_template_test_item (pattern_id, item_id)
SELECT 9000 + p, id
FROM golden_item, generate_series(1, 2) p
WHERE status = 'FAILED' AND n BETWEEN 11 AND 22 AND (n % 3 = 0 OR p = 1);

INSERT INTO clusters (id, index_id, project_id, launch_id, message)
SELECT 9000 + k * 10 + c, 9000 + k * 10 + c, 9001, 9000 + k, 'cluster ' || c
FROM generate_series(1, 28) k, generate_series(1, 2) c;

INSERT INTO clusters_test_item (cluster_id, item_id)
SELECT 9000 + k * 10 + c, id
FROM golden_item, generate_series(1, 2) c
WHERE k <= 28 AND n BETWEEN 11 AND 22 AND (n % 3 = c OR n % 6 = 0);

-- logs of launches 1, 2 and 6: 9 per step, 4 per nested step
INSERT INTO attachment (id, file_id, thumbnail_id, content_type, project_id, launch_id, item_id, file_size, creation_date, file_name)
SELECT 9000000 + (k * 1000 + n) * 10 + a, 'file-' || k || '-' || n || '-' || a, CASE WHEN a = 1 THEN 'thumb-' || n END,
       CASE WHEN a = 1 THEN 'image/png' ELSE 'text/plain' END, 9001, 9000 + k, id, 100 + a, '2020-02-02', CASE WHEN a = 1 THEN 'shot.png' END
FROM golden_item, generate_series(1, 2) a
WHERE k IN (1, 2, 6) AND (n BETWEEN 11 AND 13 OR n >= 40);

INSERT INTO log (id, uuid, log_time, log_message, item_id, launch_id, last_modified, log_level, attachment_id, project_id, cluster_id)
SELECT 9000000 + (k * 1000 + n) * 20 + l,
       'golden-log-' || k || '-' || n || '-' || l,
       timestamp '2020-02-01' + k * interval '1 hour' + n * interval '7 second' + (n % 3) * interval '1 minute' + l * interval '3 second',
       CASE WHEN l % 3 = 0 THEN 'golden failure ' ELSE 'message ' END || n || ' ' || l,
       id,
       NULL,
       '2020-02-02',
       (ARRAY [5000, 10000, 20000, 30000, 40000, 50000, 90000])[(l + n) % 7 + 1],
       CASE WHEN l < 3 AND (n BETWEEN 11 AND 13 OR n >= 40) THEN 9000000 + (k * 1000 + n) * 10 + l END,
       9001,
       NULL
FROM golden_item, generate_series(1, 9) l
WHERE k IN (1, 2, 6) AND n > 10 AND (n < 50 OR l < 5) AND n <> 51;

INSERT INTO log (id, uuid, log_time, log_message, item_id, launch_id, last_modified, log_level, project_id)
SELECT 9900000 + l, 'golden-launch-log-' || l, timestamp '2020-02-01' + l * interval '1 second', 'launch log ' || l, NULL, 9001,
       '2020-02-02', 20000, 9001
FROM generate_series(1, 3) l;

INSERT INTO owned_entity (id, owner, project_id)
VALUES (9001, 'golden2@example.com', 9001),
       (9002, 'golden2@example.com', 9001);
INSERT INTO filter (id, name, target, description)
VALUES (9001, 'golden all', 'Launch', NULL),
       (9002, 'golden failed', 'Launch', NULL);
INSERT INTO filter_condition (filter_id, condition, value, search_criteria, negative)
VALUES (9001, 'CONTAINS', 'a', 'name', FALSE),
       (9002, 'GREATER_THAN_OR_EQUALS', '1', 'statistics$executions$failed', FALSE),
       (9002, 'HAS', 'build:b1', 'compositeAttribute', FALSE);
INSERT INTO filter_sort (filter_id, field, direction)
VALUES (9001, 'startTime', 'DESC'),
       (9001, 'number', 'DESC'),
       (9002, 'statistics$executions$total', 'DESC'),
       (9002, 'startTime', 'DESC');

ANALYZE test_item, test_item_results, launch, log, statistics, launch_statistics;
