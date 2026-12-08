-- Personal organization of the default user (id = 2) with a project holding a component health check
-- widget of that user whose materialized view is still rendering
INSERT INTO organization (id, name, slug, organization_type, owner_id)
VALUES (100, 'default personal organization', 'default-personal-organization', 'PERSONAL', 2);

INSERT INTO project (id, name, key, slug, created_at, organization_id)
VALUES (100, 'default_personal_project', 'default_personal_project', 'default-personal-project', now(), 100);

INSERT INTO owned_entity (id, owner, project_id)
VALUES (100, (SELECT login FROM users WHERE id = 2), 100);

INSERT INTO widget (id, name, description, widget_type, items_count, widget_options)
VALUES (100, 'health check', NULL, 'componentHealthCheckTable', 10, '{
  "options": {
    "state": "rendering",
    "viewName": "widget_100_100"
  }
}');
