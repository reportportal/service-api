-- Unusual attributes for the filters by attributes, is added to golden-read-fill.sql.
-- Covers: no attributes at all, only system ones, attributes without the system flag, missing and empty keys and values,
-- separators inside of keys and values, duplicates, characters that have a meaning in an array literal.
-- Values that are sorted are compared letter to letter or letter to digit, never punctuation to a letter or digit at
-- the deciding position: that order depends on the collation of the database ("bb:c" and "b3", not "b:c" and "b3").

CREATE TEMPORARY TABLE golden_attribute (shape INT, key VARCHAR, value VARCHAR, system BOOLEAN) ON COMMIT DROP;
INSERT INTO golden_attribute
VALUES (2, 'agent', 'golden', TRUE),
       (3, 'nul', 'sys', NULL),
       (4, NULL, 'x:y', FALSE),
       (4, NULL, '', FALSE),
       (5, '', 'x', FALSE),
       (5, '', '', FALSE),
       (6, 'a:bb', 'c', FALSE),
       (6, 'a', 'bb:c', FALSE),
       (7, 'a', '', FALSE),
       (7, 'url', 'http://h:80/p?q=1', FALSE),
       (8, NULL, 'solo', FALSE),
       (9, 'quote"q', 'it''s {a},b\c', FALSE),
       (9, 'null', 'null', FALSE),
       (10, 'env', 'qa', FALSE),
       (10, 'env', 'qa', FALSE),
       (10, 'env', 'qa', TRUE),
       (10, 'envy', 'qaz', FALSE),
       (11, NULL, 'env:', FALSE),
       (11, NULL, 'env:qa', FALSE),
       (12, NULL, 'hidden', TRUE),
       (12, '', '', TRUE),
       (13, 'env', 'qa', TRUE),
       (13, 'smoke', 'env', FALSE),
       (14, 'env', 'dev', NULL),
       (14, NULL, 'smoke', FALSE);

INSERT INTO launch (id, uuid, project_id, user_id, name, start_time, end_time, number, last_modified, mode, status,
                    has_retries, rerun, approximate_duration, launch_type)
SELECT 9100 + s,
       'golden-attributes-' || s,
       9001,
       9002,
       CASE WHEN s % 2 = 0 THEN 'attributes' ELSE 'alpha' END,
       timestamp '2020-03-01' + s * interval '1 hour',
       timestamp '2020-03-01 00:30' + s * interval '1 hour',
       100 + s,
       timestamp '2020-03-01',
       'DEFAULT',
       CASE WHEN s % 3 = 0 THEN 'FAILED' ELSE 'PASSED' END::status_enum,
       FALSE,
       FALSE,
       0,
       'AUTOMATION'
FROM generate_series(1, 14) s;

INSERT INTO launch_attribute (key, value, launch_id, system)
SELECT key, value, 9100 + shape, system
FROM golden_attribute;

INSERT INTO launch_statistics (s_counter, launch_id, statistics_field_id)
SELECT 5 + s, 9100 + s, sf_id
FROM generate_series(1, 14) s, statistics_field
WHERE name IN ('statistics$executions$total', 'statistics$executions$passed');

-- each shape of item attributes under each shape of launch attributes, id = 2000000 + launch shape * 100 + item shape
INSERT INTO test_item (item_id, uuid, name, type, start_time, last_modified, path, unique_id, test_case_id, test_case_hash,
                       has_children, has_retries, has_stats, launch_id)
SELECT 2000000 + l * 100 + s,
       'golden-attributes-item-' || l || '-' || s,
       'item ' || s,
       'STEP',
       timestamp '2020-03-01' + l * interval '1 hour' + s * interval '1 minute',
       timestamp '2020-03-01',
       (2000000 + l * 100 + s)::text::ltree,
       'auto:attributes' || s,
       'attributes' || s,
       88000 + s,
       FALSE,
       FALSE,
       TRUE,
       9100 + l
FROM generate_series(1, 14) l, generate_series(1, 14) s;

INSERT INTO test_item_results (result_id, status, end_time, duration)
SELECT item_id, CASE WHEN item_id % 2 = 0 THEN 'FAILED' ELSE 'PASSED' END::status_enum, start_time + interval '1 second', 1
FROM test_item
WHERE item_id BETWEEN 2000000 AND 2999999;

INSERT INTO item_attribute (key, value, item_id, system)
SELECT key, value, 2000000 + l * 100 + shape, system
FROM golden_attribute, generate_series(1, 14) l;

INSERT INTO statistics (s_counter, item_id, statistics_field_id)
SELECT 1, item_id, f.sf_id
FROM test_item, statistics_field f
WHERE item_id BETWEEN 2000000 AND 2999999
  AND f.name IN ('statistics$executions$total',
                 CASE WHEN item_id % 2 = 0 THEN 'statistics$executions$failed' ELSE 'statistics$executions$passed' END);

INSERT INTO owned_entity (id, owner, project_id)
VALUES (9003, 'golden2@example.com', 9001),
       (9004, 'golden2@example.com', 9001),
       (9005, 'golden2@example.com', 9001),
       (9006, 'golden2@example.com', 9001);
INSERT INTO filter (id, name, target, description)
VALUES (9003, 'golden any attribute', 'Launch', NULL),
       (9004, 'golden not attribute', 'Launch', NULL),
       (9005, 'golden two attributes', 'Launch', NULL),
       (9006, 'golden attribute launches', 'Launch', NULL);
INSERT INTO filter_condition (filter_id, condition, value, search_criteria, negative)
VALUES (9003, 'ANY', 'env:qa,smoke', 'compositeAttribute', FALSE),
       (9004, 'HAS', 'env:qa', 'compositeAttribute', TRUE),
       (9004, 'CONTAINS', 'a', 'name', FALSE),
       (9005, 'HAS', 'env:qa,build:', 'compositeAttribute', FALSE),
       (9005, 'HAS', 'env', 'attributeKey', FALSE),
       (9005, 'GREATER_THAN_OR_EQUALS', '1', 'statistics$executions$total', FALSE),
       (9006, 'CONTAINS', 'golden-attributes', 'uuid', FALSE);
INSERT INTO filter_sort (filter_id, field, direction)
VALUES (9003, 'startTime', 'DESC'),
       (9004, 'startTime', 'DESC'),
       (9005, 'attributeKey', 'DESC'),
       (9005, 'startTime', 'DESC'),
       (9006, 'startTime', 'DESC');

ANALYZE launch, launch_attribute, test_item, item_attribute;
