// Sly 3 Europe (SCES-53409): where the USA executable's addresses are in the PAL executable. Offsets only; no
// game data. Bolt Native (engines/safehouse/sly3_regionmap_pal.inc), applied by patch_android.py.
// The code ranges come from OpenThievius/sly3-decomp's pairing of the two releases' functions (config/eu/map.tsv,
// AGPL-3.0-or-later: addresses only); the data ranges from the addresses each PAL function builds against the
// USA data its decompiled C names, checked against the class table (227 rows), the part tables (387 entries), the
// world and movie keys, the BIF table and the jump tables.
// {first USA address, PAL address minus USA address}: each range runs to the next one
static const REGIONRANGE s_amapPal3[] = {
    {0x100000, 0},
    {0x14FA38, -8},
    {0x16FAE8, -16},
    {0x194280, 504},
    {0x196050, 696},
    {0x1961D0, 688},
    {0x196768, 672},
    {0x1C9D70, 680},
    {0x1CAAC0, 848},
    {0x1CE8F0, 912},
    {0x1CF578, 928},
    {0x1D19D0, 936},
    {0x1D2080, 960},
    {0x1DAA08, 1104},
    {0x1DABD8, 1144},
    {0x1F9820, 1120},
    {0x221AC8, 1216},
    {0x225EE8, 1640},
    {0x25C930, 1648},
    {0x265308, 1672},
    {0x271978, 1696},
    {0x293280, 1664},
    {0x3174C0, 1728},
    {0x317F38, 2432},
    {0x3242A0, 2384},
    {0x326440, 2400},
    {0x32CA80, 2432},
    {0x345FC0, 2696},
    {0x346FC0, 2688},
    {0x388C44, 3712},
    {0x467BE4, 5760},
};
