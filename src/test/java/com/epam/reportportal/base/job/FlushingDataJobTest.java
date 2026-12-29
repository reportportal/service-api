/*
 * Copyright 2026 EPAM Systems
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */


package com.epam.reportportal.base.job;

import static org.mockito.Mockito.inOrder;

import com.epam.reportportal.base.job.service.DemoDataFlushingService;
import com.epam.reportportal.base.job.service.DemoWorldReseedService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * The nightly flush job flushes first and then asks for the reseed, which decides itself whether it runs.
 */
@ExtendWith(MockitoExtension.class)
class FlushingDataJobTest {

  @Mock
  private DemoDataFlushingService flushingService;

  @Mock
  private DemoWorldReseedService reseedService;

  @InjectMocks
  private FlushingDataJob job;

  @Test
  void flushesThenReseeds() {
    job.execute(null);

    InOrder order = inOrder(flushingService, reseedService);
    order.verify(flushingService).flush();
    order.verify(reseedService).reseed();
  }
}
