package com.epam.reportportal.base.infrastructure.persistence.dao;

import static com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JStaleMaterializedView.STALE_MATERIALIZED_VIEW;

import com.epam.reportportal.base.infrastructure.persistence.entity.materialized.StaleMaterializedView;
import java.util.Optional;
import org.jooq.DSLContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

/**
 * Implements {@link StaleMaterializedViewRepository}.
 *
 * @author <a href="mailto:ivan_budayeu@epam.com">Ivan Budayeu</a>
 */
@Repository
public class StaleMaterializedViewRepositoryImpl implements StaleMaterializedViewRepository {

  private final DSLContext dsl;

  @Autowired
  public StaleMaterializedViewRepositoryImpl(DSLContext dsl) {
    this.dsl = dsl;
  }

  @Override
  public Optional<StaleMaterializedView> findById(Long id) {
    return dsl.select()
        .from(STALE_MATERIALIZED_VIEW)
        .where(STALE_MATERIALIZED_VIEW.ID.eq(id))
        .fetchOptionalInto(StaleMaterializedView.class);
  }

  @Override
  public StaleMaterializedView insert(StaleMaterializedView view) {
    // the same view can be registered twice in one transaction (deleting a user removes the content
    // of the user's widgets and then of the widgets of the user's personal projects), so an existing
    // registration is kept
    Long id = dsl.insertInto(STALE_MATERIALIZED_VIEW)
        .columns(STALE_MATERIALIZED_VIEW.NAME, STALE_MATERIALIZED_VIEW.CREATION_DATE)
        .values(view.getName(), view.getCreationDate())
        .onConflict(STALE_MATERIALIZED_VIEW.NAME)
        .doNothing()
        .returningResult(STALE_MATERIALIZED_VIEW.ID)
        .fetchOptional(STALE_MATERIALIZED_VIEW.ID)
        .orElseGet(() -> dsl.select(STALE_MATERIALIZED_VIEW.ID)
            .from(STALE_MATERIALIZED_VIEW)
            .where(STALE_MATERIALIZED_VIEW.NAME.eq(view.getName()))
            .fetchOne(STALE_MATERIALIZED_VIEW.ID));
    view.setId(id);
    return view;
  }
}
