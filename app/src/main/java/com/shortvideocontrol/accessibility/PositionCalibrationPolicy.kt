package com.shortvideocontrol.accessibility

/** Defines the only page shape whose calibrated tap positions are consumed. */
object PositionCalibrationPolicy {

    fun isEligible(page: PageContext?): Boolean =
        page != null &&
                page.isShortVideoApp &&
                page.state == PageState.NORMAL &&
                page.layout == PageLayout.VERTICAL_VIDEO &&
                page.tag != PageDetector.TAG_BILI_DETAIL
}
