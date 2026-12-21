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
package com.epam.reportportal.base.core.marketplace;

/**
 * Which bound of a version's range the running release falls outside. Plain strings on the wire,
 * like advisory severity, so a client compares them without knowing a Java enum's spelling.
 *
 * <p>The three send an operator different ways: {@link #LOWER} means upgrade ReportPortal,
 * {@link #UPPER} means the plugin author has not declared support for this release yet, and
 * {@link #CEILING} means the marketplace operator narrowed a range the author still claims.
 */
public final class FailedBound {

  /** The release is older than the version's lower bound. */
  public static final String LOWER = "lower";
  /** The release is newer than the author's upper bound. */
  public static final String UPPER = "upper";
  /** The author's range covers the release; the operator's ceiling does not. */
  public static final String CEILING = "ceiling";

  private FailedBound() {
    // constants
  }
}
