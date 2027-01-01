package com.tacz.legacy.addon

import com.tacz.legacy.common.config.ConfigOption
import net.minecraftforge.common.config.Configuration

/**
 * 에드온 하나의 설정 정의. 설정 파일의 분류 이름이 [id]이고, 모든 에드온은 첫 항목으로 `Enabled`를 갖는다.
 *
 * @param synced 게임 규칙에 영향을 주어 서버가 접속한 클라이언트에 보내는 항목
 * @param local 화면과 조작처럼 각자의 파일을 따르는 항목
 */
internal class AddonDefinition<V : Any>(
    val id: String,
    private val comment: String,
    val values: (AddonConfigValues) -> V,
    val synced: List<ConfigOption<V, *>>,
    val local: List<ConfigOption<V, *>> = emptyList(),
    /** 적용되는 값이 바뀐 뒤(읽기, 설정 화면, 서버 접속과 접속 종료)에 부른다 */
    val onChanged: () -> Unit = {},
) {
    val options: List<ConfigOption<V, *>> = synced + local

    fun load(cfg: Configuration, target: AddonConfigValues, defaults: AddonConfigValues) {
        cfg.addCustomCategoryComment(id, comment)
        options.forEach { it.load(cfg, values(target), values(defaults)) }
    }

    fun copyLocal(from: AddonConfigValues, to: AddonConfigValues): Unit = local.forEach { it.copy(values(from), values(to)) }

    /** 동기화 메시지에서 쓰는 이름. 서버 설정의 키와 겹치지 않는다 */
    fun syncKey(option: ConfigOption<V, *>): String = "addon/${option.category}/${option.key}"
}
