// AVIN Avant 4 fork: the upstream seven-button dock, for the tests whose geometry is tuned to it.
package io.github.seijikohara.femto.testfixtures

import io.github.seijikohara.femto.data.dock.DockNavId
import io.github.seijikohara.femto.ui.home.components.DockConfig

/**
 * The dock as upstream ships it: the fork's CD and restart buttons hidden. The edit-mode and pill tests pin layout
 * thresholds picked for seven buttons; the fork's nine-button dock is checked on the head unit's own display instead.
 */
internal val UpstreamDockConfig = DockConfig(navHidden = setOf(DockNavId.CD, DockNavId.POWER))
