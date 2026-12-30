package com.epam.reportportal.base.infrastructure.persistence.dao;

import static com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JStaleMaterializedView.STALE_MATERIALIZED_VIEW;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.epam.reportportal.base.infrastructure.persistence.entity.materialized.StaleMaterializedView;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.time.Instant;
import java.util.Optional;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * @author <a href="mailto:ivan_budayeu@epam.com">Ivan Budayeu</a>
 */
class StaleMaterializedViewRepositoryTest extends BaseMvcTest {

  @Autowired
  private StaleMaterializedViewRepository staleMaterializedViewRepository;

  @Autowired
  private DSLContext dsl;

  @Test
  void shouldInsertAndSetId() {

    final StaleMaterializedView staleMaterializedView = new StaleMaterializedView();
    staleMaterializedView.setName("test");
    staleMaterializedView.setCreationDate(Instant.now());

    final StaleMaterializedView result = staleMaterializedViewRepository.insert(
        staleMaterializedView);

    assertNotNull(staleMaterializedView.getId());
    assertNotNull(result.getId());
    assertEquals(result.getId(), staleMaterializedView.getId());

    final Optional<StaleMaterializedView> found = staleMaterializedViewRepository.findById(
        result.getId());
    assertTrue(found.isPresent());

    final Optional<StaleMaterializedView> notFound = staleMaterializedViewRepository.findById(
        result.getId() + 1);
    assertTrue(notFound.isEmpty());

  }

  @Test
  void shouldKeepExistingRegistrationWhenViewIsInsertedTwice() {
    final StaleMaterializedView first = new StaleMaterializedView();
    first.setName("widget_1_1");
    first.setCreationDate(Instant.now());
    staleMaterializedViewRepository.insert(first);

    final StaleMaterializedView second = new StaleMaterializedView();
    second.setName("widget_1_1");
    second.setCreationDate(Instant.now());
    final StaleMaterializedView result = staleMaterializedViewRepository.insert(second);

    assertEquals(first.getId(), result.getId());
    assertEquals(1, dsl.fetchCount(STALE_MATERIALIZED_VIEW,
        STALE_MATERIALIZED_VIEW.NAME.eq("widget_1_1")));
  }

}
