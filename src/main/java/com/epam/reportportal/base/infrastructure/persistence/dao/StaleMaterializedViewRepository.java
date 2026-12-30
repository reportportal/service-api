package com.epam.reportportal.base.infrastructure.persistence.dao;

import com.epam.reportportal.base.infrastructure.persistence.entity.materialized.StaleMaterializedView;
import java.util.Optional;

/**
 * Flags materialized views that need a refresh job.
 *
 * @author <a href="mailto:ivan_budayeu@epam.com">Ivan Budayeu</a>
 */
public interface StaleMaterializedViewRepository {

  Optional<StaleMaterializedView> findById(Long id);

  /**
   * Registers the view as stale. A view that is already registered keeps its registration.
   *
   * @param view the view to register
   * @return the view with the id of its registration
   */
  StaleMaterializedView insert(StaleMaterializedView view);
}
