-- Launch 901: no item has two tickets and no two tickets have the same date. Launch 902: the items share their tickets.
INSERT INTO launch (id, uuid, project_id, user_id, name, start_time, number, last_modified, mode, status, has_retries, rerun,
                    approximate_duration)
VALUES (901, 'unique-bugs-1', 1, 1, 'unique bugs 1', '2026-01-01', 1, '2026-01-01', 'DEFAULT', 'FAILED', FALSE, FALSE, 0),
       (902, 'unique-bugs-2', 1, 1, 'unique bugs 2', '2026-01-02', 1, '2026-01-02', 'DEFAULT', 'FAILED', FALSE, FALSE, 0);

INSERT INTO test_item (item_id, uuid, name, type, start_time, last_modified, path, unique_id, has_children, has_retries,
                       has_stats, launch_id, test_case_hash)
SELECT id, 'unique-bugs-' || id, 'case ' || id, 'STEP', '2026-01-01', '2026-01-01', id::text::ltree, 'unique-bugs-' || id,
       FALSE, FALSE, TRUE, CASE WHEN id < 9020 THEN 901 ELSE 902 END, id
FROM unnest(ARRAY [9011, 9012, 9013, 9014, 9021, 9022, 9023]) id;

INSERT INTO test_item_results (result_id, status, end_time, duration)
SELECT item_id, 'FAILED', '2026-01-01', 1 FROM test_item WHERE launch_id IN (901, 902);

INSERT INTO issue (issue_id, issue_type, issue_description)
SELECT item_id, 1, '' FROM test_item WHERE launch_id IN (901, 902);

INSERT INTO item_attribute (key, value, item_id, system)
SELECT 'os', value, item_id, FALSE FROM test_item, unnest(ARRAY ['linux', 'mac']) value WHERE item_id IN (9011, 9021, 9022)
UNION ALL
SELECT 'hidden', 'system', item_id, TRUE FROM test_item WHERE item_id IN (9011, 9012);

INSERT INTO ticket (id, ticket_id, submitter, submit_date, bts_url, bts_project, url)
SELECT id, ticket_id, 'reporter', date::timestamp, 'https://bts/' || id, 'BUG', 'https://bts/' || id
FROM (VALUES (9001, 'ONE-1', '2026-01-10'),
             (9002, 'ONE-2', '2026-01-12'),
             (9003, 'ONE-3', '2026-01-11'),
             (9004, 'SHARED-NEW', '2026-02-02'),
             (9005, 'SHARED-OLD', '2026-01-01'),
             (9006, 'SAME-DATE-1', '2026-01-15'),
             (9007, 'SAME-DATE-2', '2026-01-15'),
             (9008, 'TWO-TRACKERS', '2026-01-05'),
             (9009, 'TWO-TRACKERS', '2026-01-04')) t(id, ticket_id, date);

-- the links are in the reverse order of the ids, so the expected order does not come from the order of the rows
INSERT INTO issue_ticket (issue_id, ticket_id)
VALUES (9014, 9003), (9013, 9002), (9012, 9001), (9011, 9001),
       (9023, 9004), (9022, 9009), (9022, 9008), (9022, 9007), (9022, 9006), (9022, 9005), (9022, 9004),
       (9021, 9007), (9021, 9006), (9021, 9005), (9021, 9004);
