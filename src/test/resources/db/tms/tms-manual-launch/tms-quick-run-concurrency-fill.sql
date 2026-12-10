-- Committed (non-transactional) data for the concurrent Quick Run test: requests in parallel
-- threads cannot see data of an uncommitted test transaction. Project 1 (superadmin_personal).
-- Cleaned up by tms-quick-run-concurrency-clean.sql.
INSERT INTO tms_test_folder (id, name, description, parent_id, project_id)
VALUES (9900, 'Quick Run Concurrency Folder', NULL, NULL, 1);

INSERT INTO tms_test_case (id, name, description, priority, test_folder_id, project_id, display_id, created_at, updated_at)
VALUES (9900, 'Quick Run Concurrency Case 1', NULL, 'MEDIUM', 9900, 1, 'TC-9900', NOW(), NOW()),
       (9901, 'Quick Run Concurrency Case 2', NULL, 'MEDIUM', 9900, 1, 'TC-9901', NOW(), NOW());

INSERT INTO tms_test_case_version (id, test_case_id, name, is_default, is_draft)
VALUES (9900, 9900, 'Version 1', true, false),
       (9901, 9901, 'Version 1', true, false);

INSERT INTO tms_test_plan (id, name, description, project_id, display_id, created_at, updated_at)
VALUES (9900, 'Quick Run Concurrency Plan', NULL, 1, 'TP-9900', NOW(), NOW());

INSERT INTO tms_test_plan_test_case (test_plan_id, test_case_id)
VALUES (9900, 9900), (9900, 9901);
