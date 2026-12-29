package com.tacz.legacy.api.client.event

import net.minecraftforge.fml.common.eventhandler.Cancelable
import net.minecraftforge.fml.common.eventhandler.Event

/** 渲染第一人称手持物品前的摇晃，取消后本次不摇晃（与上游 RenderItemInHandBobEvent 相同） */
public open class RenderItemInHandBobEvent : Event() {
    /** 受伤时的倾斜 */
    @Cancelable
    public class BobHurt : RenderItemInHandBobEvent()

    /** 走路时的摇晃 */
    @Cancelable
    public class BobView : RenderItemInHandBobEvent()
}

/** 渲染世界前的摄像机摇晃，取消后本次不摇晃（与上游 RenderLevelBobEvent 相同） */
public open class RenderLevelBobEvent : Event() {
    @Cancelable
    public class BobHurt : RenderLevelBobEvent()

    @Cancelable
    public class BobView : RenderLevelBobEvent()
}
