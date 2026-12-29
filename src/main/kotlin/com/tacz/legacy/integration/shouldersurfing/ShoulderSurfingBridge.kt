package com.tacz.legacy.integration.shouldersurfing

import com.tacz.legacy.api.item.IGun
import com.teamderpy.shouldersurfing.api.IShoulderSurfingPlugin
import com.teamderpy.shouldersurfing.api.IShoulderSurfingRegistrar
import com.teamderpy.shouldersurfing.api.ShoulderSurfingPlugin
import com.teamderpy.shouldersurfing.config.Perspective

/** 直接引用 Shoulder Surfing 类的部分，只能经 [ShoulderSurfingCompat] 调用 */
internal object ShoulderSurfingBridge {
    fun isShoulderSurfing(): Boolean = Perspective.current() == Perspective.SHOULDER_SURFING
}

/** 由 Shoulder Surfing 按注解找到并创建：手持枪械时视为正在瞄准（自适应准星与视角切换） */
@ShoulderSurfingPlugin
public class TACZShoulderSurfingPlugin : IShoulderSurfingPlugin {
    override fun register(registrar: IShoulderSurfingRegistrar) {
        registrar.registerAdaptiveItemCallback { _, entity -> entity.heldItemMainhand.item is IGun }
    }
}
