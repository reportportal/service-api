-- Three activities of the test case 100 and one of another test case, which must never be returned
insert into activity(created_at, action, event_name, priority, object_id, object_name, object_type, project_id, details,
                     subject_id, subject_name, subject_type, organization_id)
values (now() - interval '3 day', 'CREATE', 'Created Test Case', 'LOW', 100, 'Login', 'TMS_TEST_CASE', 2,
        '{"history": []}', 2, 'default', 'USER', 1),
       (now() - interval '2 day', 'UPDATE', 'Updated external ID', 'LOW', 100, 'Login', 'TMS_TEST_CASE', 2,
        '{"history": [{"field": "externalId", "oldValue": "old-ext", "newValue": "new-ext"}]}',
        2, 'default', 'USER', 1),
       (now() - interval '1 day', 'UPDATE', 'Updated description', 'LOW', 100, 'Login', 'TMS_TEST_CASE', 2,
        '{"history": [{"field": "description", "oldValue": "", "newValue": "first, second"}]}',
        2, 'john_smith', 'USER', 1),
       (now() - interval '1 day', 'CREATE', 'Created Test Case', 'LOW', 101, 'Logout', 'TMS_TEST_CASE', 2,
        '{"history": [{"field": "externalId", "oldValue": "old-ext", "newValue": "new-ext"}]}',
        2, 'john_smith', 'USER', 1);
