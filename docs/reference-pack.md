# Vita 3.23.0 reference descriptors
Parsed UnityFS v8, serialized assets v22, decoded ASTC 6x6 using Mesa GL_KHR_texture_compression_astc_ldr and matched render-data keys to atlas rectangles. 746 crops; 722 usable numeric descriptors; 419 distinct sprite names. 42 CardFaceRank classic identities bundled. The full pack is separately supplied for import. No original sprite images included.
Format: UTF-8 first line VITA-TEMPLATES-1, subsequent name TAB base64 64-byte descriptor. Four 2-bit channels (dark, red, green, blue), 8x8 normalized symbol box from 18x18 RGB samples. Unknown and ambiguous identities remain blank. Identity alone never authorizes a move. Category rules and hidden positions are not yet established.

0.1.8: the exact 79,774-byte original 722-entry TSV is bundled in assets/vita_templates_full.tsv. SHA-256 f5dac93469a0eb98c08f27ec51940731522d8173a1e104b86a9b148ef11edd05. Custom imports remain optional; reset restores the full built-in pack.
