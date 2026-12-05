/** Generate a legal default namespace without transliterating or changing a player's display name. */
export function creationModId(name: string, fallback: string): string {
  const slug = name.toLowerCase().replace(/[^a-z0-9_]+/g, '_').replace(/^_+|_+$/g, '');
  const value = /^[a-z]/.test(slug) ? slug : slug ? `work_${slug}` : fallback;
  return value.slice(0, 32).padEnd(2, '_');
}

/** A starter idea as [Chinese, English] text. */
export type CreationIdea = readonly [string, string];

/**
 * Starter ideas that the workspace can actually make: a data pack has no blocks or items,
 * and a resource pack only changes how the game looks and sounds.
 */
export function creationIdeas(kind: string | undefined): readonly CreationIdea[] {
  if (kind === 'data_pack') return [
    ['添加一个用铁锭合成鞍的配方', 'Add a recipe that crafts a saddle from iron ingots'],
    ['让僵尸额外掉落几颗铁粒', 'Make zombies also drop a few iron nuggets'],
  ];
  if (kind === 'resource_pack') return [
    ['换一张钻石剑的贴图', 'Give the diamond sword a new texture'],
    ['把草方块改成秋天的颜色', 'Give grass blocks autumn colors'],
  ];
  return [
    ['做一块会发光的矿石', 'Create a glowing ore'],
    ['做一把有特殊效果的剑', 'Create a sword with a special effect'],
  ];
}
