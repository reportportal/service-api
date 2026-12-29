DELETE FROM attachment WHERE launch_id IN (9800, 9801);
DELETE FROM launch WHERE id IN (9800, 9801);
DELETE FROM launch_number WHERE launch_name LIKE 'log batch%';
