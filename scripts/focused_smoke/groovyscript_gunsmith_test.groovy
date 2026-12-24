// FocusedSmoke：GroovyScript 枪械工作台配方接口测试（FOCUSED_SMOKE_WITH_GROOVYSCRIPT=true 时复制到 run/groovy/postInit）
def table = mods.tacz.gun_smith_table

table.removeRecipe('tacz:gun/aa12')
table.removeByOutput(table.gun('tacz:ak47'))
table.addRecipe('tacz_test:gun/cheap_m4a1', table.gun('tacz:m4a1'), [item('minecraft:iron_ingot') * 2, ore('stickWood')])
table.addRecipe('tacz_test:ammo/bulk_9mm', table.ammo('tacz:9mm', 60), [item('minecraft:gunpowder') * 3], 'tacz:ammo', 'tacz:ammo_workbench')
