/**
 * Typed façade over `modules.mjs` — the only registry entry point for `.ts` / `.vue` files.
 *
 * The registry data lives in plain ESM (so `node --test` can import it); every runtime
 * value is re-exported here with an explicit type, so no `any` reaches the components.
 * `LegacyTool` stays declared in `store.ts` (TS cannot derive a literal union from a JS
 * array); `tests/modules.test.mjs` asserts the registry keys and that union are the same set.
 */
import {
  MODULES as RAW,
  DEFAULT_LEGACY_TOOL as RAW_FALLBACK,
  navItems as rawNavItems,
  toolEntries as rawToolEntries,
  legacyMeta as rawLegacyMeta,
  toolSwitchItems as rawToolSwitchItems,
  legacyToolKeys as rawLegacyToolKeys,
  moduleByKey as rawModuleByKey,
} from './modules.mjs';
import type {LegacyTool} from './store';

export interface NavBlock {
  order: number;
  label: string;
}

export interface ToolBlock {
  order: number;
  testid: string;
  title: string;
  desc: string;
}

export interface LegacyBlock {
  order: number;
  switchOrder: number;
  switchLabel: string;
  title: string;
  eyebrow: string;
  subtitle: string;
}

export interface ModuleEntry {
  key: string;
  enabled?: boolean;
  icon?: string;
  nav?: NavBlock;
  tool?: ToolBlock;
  legacy?: LegacyBlock;
}

export interface NavItem {
  view: string;
  label: string;
  icon: string;
  testid: string;
  bottomTestid: string;
}

export interface ToolEntry {
  id: LegacyTool;
  icon: string;
  title: string;
  desc: string;
  testid: string;
}

export interface LegacyMeta {
  title: string;
  eyebrow: string;
  subtitle: string;
  icon: string;
}

export interface SwitchItem {
  id: LegacyTool;
  label: string;
  icon: string;
}

export const MODULES: ModuleEntry[] = RAW as unknown as ModuleEntry[];

export const DEFAULT_LEGACY_TOOL: LegacyTool = RAW_FALLBACK as unknown as LegacyTool;

export function navItems(mods: ModuleEntry[] = MODULES): NavItem[] {
  return rawNavItems(mods) as unknown as NavItem[];
}

export function toolEntries(mods: ModuleEntry[] = MODULES): ToolEntry[] {
  return rawToolEntries(mods) as unknown as ToolEntry[];
}

export function legacyMeta(mods: ModuleEntry[] = MODULES): Record<LegacyTool, LegacyMeta> {
  return rawLegacyMeta(mods) as unknown as Record<LegacyTool, LegacyMeta>;
}

export function toolSwitchItems(mods: ModuleEntry[] = MODULES): SwitchItem[] {
  return rawToolSwitchItems(mods) as unknown as SwitchItem[];
}

export function legacyToolKeys(mods: ModuleEntry[] = MODULES): LegacyTool[] {
  return rawLegacyToolKeys(mods) as unknown as LegacyTool[];
}

export function moduleByKey(key: string, mods: ModuleEntry[] = MODULES): ModuleEntry | null {
  return rawModuleByKey(key, mods) as unknown as ModuleEntry | null;
}
