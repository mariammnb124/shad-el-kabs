package com.mariam.shadelkabs

object MonitorBus {
    @Volatile
    var service: MonitorService? = null
}
