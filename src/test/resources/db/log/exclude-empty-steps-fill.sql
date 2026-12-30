-- Runs after golden-read-fill.sql. Step 2000000 with its nested steps and logs, and 2000020: a retry of it, whose items have no launch.
INSERT INTO test_item (item_id, uuid, name, type, start_time, last_modified, path, unique_id, has_children, has_retries,
                       has_stats, parent_id, retry_of, launch_id, test_case_hash)
SELECT id, 'empty-steps-' || id, name, 'STEP', timestamp '2020-03-01' + (id - 2000000) * interval '1 second', '2020-03-01',
       path::ltree, 'empty-steps-' || id, FALSE, FALSE, has_stats, parent_id, retry_of,
       CASE WHEN id < 2000020 THEN 9001 END, id
FROM (VALUES (2000000, 'parent', '2000000', TRUE, NULL::bigint, NULL::bigint),
             (2000001, 'info log', '2000000.2000001', FALSE, 2000000, NULL),
             (2000002, 'error log', '2000000.2000002', FALSE, 2000000, NULL),
             (2000003, 'no logs', '2000000.2000003', FALSE, 2000000, NULL),
             (2000004, 'child with a log', '2000000.2000004', FALSE, 2000000, NULL),
             (2000005, 'error log', '2000000.2000004.2000005', FALSE, 2000004, NULL),
             (2000006, 'empty child', '2000000.2000006', FALSE, 2000000, NULL),
             (2000007, 'no logs', '2000000.2000006.2000007', FALSE, 2000006, NULL),
             (2000008, 'info log with a file', '2000000.2000008', FALSE, 2000000, NULL),
             (2000009, 'log two levels below', '2000000.2000009', FALSE, 2000000, NULL),
             (2000010, 'no logs', '2000000.2000009.2000010', FALSE, 2000009, NULL),
             (2000011, 'error log', '2000000.2000009.2000010.2000011', FALSE, 2000010, NULL),
             (2000012, 'child is not a nested step', '2000000.2000012', FALSE, 2000000, NULL),
             (2000013, 'has statistics', '2000000.2000012.2000013', TRUE, 2000012, NULL),
             (2000020, 'retry', '2000000.2000020', TRUE, 2000000, 2000000),
             (2000021, 'error log', '2000000.2000020.2000021', FALSE, 2000020, NULL),
             (2000022, 'no logs', '2000000.2000020.2000022', FALSE, 2000020, NULL)) i(id, name, path, has_stats, parent_id, retry_of);

INSERT INTO test_item_results (result_id, status, end_time, duration)
SELECT item_id, (CASE WHEN item_id IN (2000001, 2000003) THEN 'PASSED' ELSE 'FAILED' END)::status_enum, '2020-03-02', 1
FROM test_item
WHERE item_id BETWEEN 2000000 AND 2000022;

INSERT INTO attachment (id, file_id, content_type, project_id, launch_id, item_id, file_size, creation_date)
VALUES (2000008, 'empty-steps-file', 'text/plain', 9001, 9001, 2000008, 1, '2020-03-01');

INSERT INTO log (id, uuid, log_time, log_message, item_id, last_modified, log_level, attachment_id, project_id)
SELECT id, 'empty-steps-' || id, timestamp '2020-03-01' + seconds * interval '1 second', message, item_id, '2020-03-01', level,
       attachment_id, 9001
FROM (VALUES (20000001, 0.5, 'needle in the parent', 2000000, 20000, NULL::bigint),
             (20000002, 3.5, 'needle error in the parent', 2000000, 40000, NULL),
             (20000003, 20, 'needle error in the parent', 2000000, 40000, NULL),
             (20000011, 1, 'needle', 2000001, 20000, NULL),
             (20000021, 2, 'needle error', 2000002, 40000, NULL),
             (20000022, 2.5, 'other info', 2000002, 20000, NULL),
             (20000051, 5, 'needle error', 2000005, 40000, NULL),
             (20000081, 8, 'other with a file', 2000008, 20000, 2000008),
             (20000111, 11, 'needle error', 2000011, 40000, NULL),
             (20000201, 30, 'needle error in the retry', 2000020, 40000, NULL),
             (20000211, 31, 'needle error', 2000021, 40000, NULL)) l(id, seconds, message, item_id, level, attachment_id);
