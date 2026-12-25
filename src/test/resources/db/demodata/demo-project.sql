-- Project 'internal-org1.test-project-1' (301 of full_organization_samples.sql) set up like a project the server
-- creates: the defect types and project attributes of superadmin_personal (auto-analysis switched on explicitly),
-- and a project VIEWER.
INSERT INTO issue_type_project (project_id, issue_type_id)
SELECT 301, issue_type_id
FROM issue_type_project
WHERE project_id = (SELECT id FROM project WHERE key = 'superadmin_personal');

INSERT INTO project_attribute (attribute_id, value, project_id)
SELECT pa.attribute_id, CASE WHEN a.name = 'analyzer.isAutoAnalyzerEnabled' THEN 'true' ELSE pa.value END, 301
FROM project_attribute pa
         JOIN attribute a ON a.id = pa.attribute_id
WHERE pa.project_id = (SELECT id FROM project WHERE key = 'superadmin_personal');

INSERT INTO project_user (user_id, project_id, project_role)
VALUES (106, 301, 'VIEWER');
