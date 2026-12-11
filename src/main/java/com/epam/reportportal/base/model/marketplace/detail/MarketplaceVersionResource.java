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

package com.epam.reportportal.base.model.marketplace.detail;

import com.epam.reportportal.base.model.marketplace.MarketplaceAdvisory;
import java.time.Instant;

/**
 * One row of a plugin's version history, which is one row of the versions table. Ordering is not
 * promised — the registry publishes an order of its own and the page sorts.
 *
 * @param version     published version
 * @param publishedAt when the registry published it, null when it carried no date
 * @param blocked     whether the registry refuses to serve this version any more
 * @param blockedAt   when the registry operator blocked it, or null. A block is an event with a
 *                    date, and the row says when rather than merely that.
 * @param blockReason why the operator blocked it, verbatim, or null when they gave none. This is
 *                    the one part of a block a reader cannot infer, so it travels rather than
 *                    being summarised away.
 * @param compatible whether this version runs on the release this instance reports. {@code null}
 *                   is the third answer and not a missing one: the version declares no range, or
 *                   the range cannot be read, or the instance does not know its own release. A
 *                   caller must refuse rather than guess, which is exactly what the install
 *                   handler already does with the same three cases.
 * @param requires   the range this version is judged by, verbatim and for display only — "&gt;=26.2".
 *                   A caller shows it to explain the verdict ("needs 26.2 or later, this instance
 *                   runs 26.1") and must not parse it to decide anything: {@code compatible} is
 *                   the decision, made here, and a second reading of the range on the other side
 *                   would be a second chance to disagree with the refusal that follows.
 * @param ceiling    the operator's upper bound on this version, or null when none is set
 * @param ceilingReason the operator's note on the ceiling, or null
 * @param failedBound which bound refused when {@code compatible} is false — {@code lower} (needs a
 *                   newer ReportPortal), {@code upper} (the author has not declared support for
 *                   this release) or {@code ceiling} (the marketplace operator limited it); null
 *                   whenever {@code compatible} is not false
 * @param advisory   the advisory attached to this version, or null. Per version, unlike the
 *                   plugin-level advisory, which answers whether the plugin as a whole is under
 *                   one.
 */
public record MarketplaceVersionResource(
    String version,
    Instant publishedAt,
    boolean blocked,
    Instant blockedAt,
    String blockReason,
    Boolean compatible,
    String requires,
    String ceiling,
    String ceilingReason,
    String failedBound,
    MarketplaceAdvisory advisory
) {

}
