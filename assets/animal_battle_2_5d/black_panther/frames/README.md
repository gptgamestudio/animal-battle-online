# BLACK_PANTHER (The Shadow Assassin) — Animation Frames Status

Individual multi-frame animation sequences (26 states) are **NOT yet generated** because Blender/Krita skeletal rigging tools are unavailable in this container.

Use `../artwork/black_panther_master.png` (`1024×1024` sRGBA) and `../artwork/black_panther_base_256.png` (`256×256`, feet at `y=234`) as the locked visual identity reference when rigging/animating.

## Required State Directories (26)
- `idle/` (`4` frames, `7.0` fps, loop=`True`, Android=`IDLE`): Subtle breathing, mane/tail sway, balanced guard bob
- `walk_forward/` (`4` frames, `10.0` fps, loop=`True`, Android=`WALK_FORWARD`): Contact -> passing -> recoil -> high-point advance
- `walk_backward/` (`4` frames, `9.0` fps, loop=`True`, Android=`WALK_BACK`): Defensive retreat footwork keeping guard raised
- `run/` (`4` frames, `14.0` fps, loop=`True`, Android=`RUN_DASH`): Forward-lean explosive stride / dash cycle
- `jump_takeoff/` (`2` frames, `12.0` fps, loop=`False`, Android=`JUMP`): Knee bend anticipation -> launch push-off
- `jump_airborne/` (`2` frames, `8.0` fps, loop=`True`, Android=`JUMP`): Apex tuck -> descending posture
- `jump_landing/` (`2` frames, `12.0` fps, loop=`False`, Android=`JUMP`): Impact crouch squash -> upright recovery
- `jump_forward/` (`3` frames, `10.0` fps, loop=`False`, Android=`JUMP`): Forward arc takeoff -> lean -> descend
- `jump_backward/` (`3` frames, `10.0` fps, loop=`False`, Android=`JUMP`): Back-flip / defensive retreat arc
- `crouch/` (`2` frames, `10.0` fps, loop=`False`, Android=`IDLE`): Drop into low guard -> hold (future CROUCH key)
- `guard_block/` (`2` frames, `6.0` fps, loop=`True`, Android=`BLOCK`): Braced arms/shoulder shield guard + recoil
- `punch/` (`4` frames, `16.0` fps, loop=`False`, Android=`BASIC_1`): Anticipation -> startup -> active extension -> recovery
- `kick/` (`4` frames, `12.0` fps, loop=`False`, Android=`BASIC_2`): Chamber -> pivot -> active strike -> recovery
- `jump_attack/` (`3` frames, `12.0` fps, loop=`False`, Android=`JUMP`): Aerial windup -> downward/forward strike -> follow-through
- `dodge_forward/` (`3` frames, `14.0` fps, loop=`False`, Android=`DODGE`): Low duck slip -> forward burst -> recover
- `dodge_backward/` (`3` frames, `14.0` fps, loop=`False`, Android=`DODGE`): Quick step back -> evade arch -> recover
- `hit_light/` (`3` frames, `14.0` fps, loop=`False`, Android=`HIT`): Head snap -> torso flinch -> reset
- `hit_heavy/` (`3` frames, `10.0` fps, loop=`False`, Android=`HIT`): Deep recoil stagger -> guard break lean -> recover
- `knockdown/` (`4` frames, `10.0` fps, loop=`False`, Android=`KO_DEFEAT`): Launch stagger -> mid-air tilt -> ground impact -> flat
- `recovery/` (`3` frames, `10.0` fps, loop=`False`, Android=`KO_DEFEAT`): Roll/push-up -> one-knee rise -> fighting stance
- `ko/` (`4` frames, `8.0` fps, loop=`False`, Android=`KO_DEFEAT`): Defeat collapse held flat on canvas
- `victory/` (`4` frames, `6.0` fps, loop=`True`, Android=`VICTORY`): Signature roar/flex celebration loop
- `defeat/` (`3` frames, `6.0` fps, loop=`False`, Android=`KO_DEFEAT`): Exhausted kneeling/collapsed defeat pose
- `skill_1/` (`4` frames, `10.0` fps, loop=`False`, Android=`SKILL_1`): Signature Skill 1 anticipation/startup/active/recovery
- `skill_2/` (`4` frames, `10.0` fps, loop=`False`, Android=`SKILL_2`): Signature Skill 2 anticipation/startup/active/recovery
- `super_attack/` (`5` frames, `10.0` fps, loop=`False`, Android=`SUPER`): Super freeze anticipation -> eruption active -> finisher pose
