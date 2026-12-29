package com.tacz.legacy.api.client.event

import net.minecraftforge.fml.common.eventhandler.Event

/** 服务端确认主副手物品已交换（与上游 SwapItemWithOffHand 相同）；此时客户端的背包已经更新 */
public class SwapItemWithOffHand : Event()
