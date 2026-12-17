-- Removes the committed data of the concurrent Quick Run test, including the Quick launches the
-- test created (test items, launch attributes and statistics go with the launch).
DELETE FROM tms_test_case_execution
WHERE launch_id IN (SELECT id FROM launch WHERE test_plan_id = 9900);
DELETE FROM launch WHERE test_plan_id = 9900;
DELETE FROM launch_number
WHERE project_id = 1 AND launch_name = 'Quick launch for Quick Run Concurrency Plan';
-- The display ID counter of manual launches was created by this test: the fills of other tests
-- insert it themselves.
DELETE FROM tms_project_sequence WHERE project_id = 1 AND entity_type = 'MANUAL_LAUNCH';
DELETE FROM tms_test_plan_test_case WHERE test_plan_id = 9900;
DELETE FROM tms_test_plan WHERE id = 9900;
DELETE FROM tms_test_case_version WHERE test_case_id IN (9900, 9901);
DELETE FROM tms_test_case WHERE id IN (9900, 9901);
DELETE FROM tms_test_folder WHERE id = 9900;
