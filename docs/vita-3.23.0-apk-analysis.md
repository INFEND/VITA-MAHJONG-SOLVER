# Vita Mahjong 3.23.0: static APK findings

The supplied APK contains assets/bin/Data/data.unity3d (96,620,944 bytes, UnityFS, Unity 2022.3.62f2), lib/arm64-v8a/libil2cpp.so and global-metadata.dat. The metadata header is not the standard IL2CPP metadata magic; complete rule reconstruction was not performed.

AssetBundle manifests include cardface, cardface_material, mahjong_sort, special_shape, special_level, color_challenge, hard_level and tile_pushv2. The cardface bundle manifest lists separate sprite atlases such as AnimalV2, Cat, ChineseStyle, Dog, FruitV1, Emoji and multiple color variants; the separate mahjongsortcardface bundle lists category atlases. These manifest references are not extracted sprite templates. The named cardface bundle is not a standalone archive entry in the APK.

Metadata strings include MahjongSortCategoryTray, MahjongSortNormalTray, MahjongSortBlockRule, MahjongSortClickRule, MahjongSortFlipTileInjector, ShuffleBoardData, CanUndo and TrayFull. These establish that distinct rules and mechanics exist, not their exact semantics.

The solver remains a screenshot-based external accessibility tool. Version 0.1.3 models only the observed four-slot pair collector and classic visible side blockers. It does not infer category-sort rules from a blue rectangle, access game memory, patch the original APK, or spend game resources automatically. Device verification and annotated screenshots are still needed.
