-- Gives the failed item 6 (launch 1, default project) an issue, so tickets can be linked to it.
insert into issue(issue_id, issue_type, issue_description, auto_analyzed, ignore_analyzer) values (6, 2, 'issue desc', false, true);
