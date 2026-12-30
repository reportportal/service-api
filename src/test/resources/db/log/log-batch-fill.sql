-- Committed data of the log batch tests: the logs are saved in transactions of their own.
-- Launch 9800 of project 2 (default_personal), launch 9801 of project 1 (superadmin_personal).
INSERT INTO launch (id, uuid, project_id, user_id, name, description, start_time, number, last_modified, mode, status)
VALUES (9800, 'log-batch-launch', 2, 2, 'log batch', 'desc', now(), 1, now(), 'DEFAULT', 'IN_PROGRESS'),
       (9801, 'log-batch-foreign-launch', 1, 1, 'log batch foreign', 'desc', now(), 1, now(), 'DEFAULT', 'IN_PROGRESS');

INSERT INTO test_item (test_case_hash, item_id, uuid, name, type, start_time, last_modified, path, unique_id, has_children, has_retries, parent_id, retry_of, launch_id)
VALUES (1, 9800, 'log-batch-suite', 'suite', 'SUITE', now(), now(), '9800', 'lb-9800', TRUE, FALSE, NULL, NULL, 9800),
       (2, 9801, 'log-batch-step', 'step', 'STEP', now(), now(), '9800.9801', 'lb-9801', FALSE, TRUE, 9800, NULL, 9800),
       (3, 9802, 'log-batch-retry', 'step', 'STEP', now(), now(), '9800.9801.9802', 'lb-9801', TRUE, FALSE, 9800, 9801, NULL),
       (4, 9803, 'log-batch-foreign-step', 'step', 'STEP', now(), now(), '9803', 'lb-9803', FALSE, FALSE, NULL, NULL, 9801),
       (5, 9804, 'log-batch-orphan', 'nested', 'STEP', now(), now(), '9800.9801.9802.9804', 'lb-9804', FALSE, FALSE, 9802, NULL, NULL),
       (6, 9805, 'log-batch-child', 'nested', 'STEP', now(), now(), '9800.9801.9805', 'lb-9805', FALSE, FALSE, 9801, NULL, NULL);

INSERT INTO test_item_results (result_id, status)
SELECT item_id, 'IN_PROGRESS' FROM test_item WHERE item_id BETWEEN 9800 AND 9805;
