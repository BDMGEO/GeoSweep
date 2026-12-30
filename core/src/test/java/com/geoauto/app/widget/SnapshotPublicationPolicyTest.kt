package com.geoauto.app.widget

import org.junit.Assert.*
import org.junit.Test

class SnapshotPublicationPolicyTest {
    @Test fun preservesPriorFrameOnlyWhenRequestedCoverageFallsBelowHalf() {
        assertTrue(SnapshotPublicationPolicy.keepForBundledMap(10, 0, true))
        assertTrue(SnapshotPublicationPolicy.keepForBundledMap(9, 4, true))
        assertFalse(SnapshotPublicationPolicy.keepForBundledMap(10, 5, true))
        assertFalse(SnapshotPublicationPolicy.keepForBundledMap(10, 0, false))
        assertFalse(SnapshotPublicationPolicy.keepForBundledMap(0, 0, true))
    }
}
