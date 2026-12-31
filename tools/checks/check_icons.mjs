#!/usr/bin/env node
/**
 * Dependency-free SVG hygiene check for GeoSweep brand assets.
 *
 * Checks `site/assets/*.svg` (or explicit CLI paths) for:
 * - Well-formed XML/SVG tag structure and root `<svg>` element
 * - No stray `<metadata>` elements
 *
 * Note: Multi-color brand logos are preserved; `currentColor` and fixed stroke
 * widths are intentionally NOT enforced.
 */

import { readdirSync, readFileSync } from 'node:fs';
import { join, resolve } from 'node:path';

const DEFAULT_DIR = resolve('site/assets');

function validateSvgMarkup(source, filePath) {
  const errors = [];

  if (!source.trim()) {
    return [`${filePath}: empty SVG file`];
  }

  // Strip XML declaration, comments, and doctype/processing instructions for structural check.
  const cleaned = source
    .replace(/<\?[\s\S]*?\?>/g, '')
    .replace(/<!--[\s\S]*?-->/g, '')
    .replace(/<!DOCTYPE[^>]*>/gi, '');

  if (/<metadata\b/i.test(cleaned)) {
    errors.push(`${filePath}: contains stray <metadata> element`);
  }

  const tagRe = /<(\/)?([A-Za-z_][\w:.-]*)((?:"[^"]*"|'[^']*'|[^>"'])*?)(\/)?>/g;
  const stack = [];
  let rootTag = null;
  let match;

  while ((match = tagRe.exec(cleaned)) !== null) {
    const [, isClose, tagName, attrs, selfClose] = match;
    if (isClose) {
      if (stack.length === 0) {
        errors.push(`${filePath}: unexpected closing tag </${tagName}>`);
        continue;
      }
      const openTag = stack.pop();
      if (openTag !== tagName) {
        errors.push(`${filePath}: mismatched closing tag </${tagName}> (expected </${openTag}>)`);
      }
    } else {
      if (rootTag === null) {
        rootTag = tagName;
      }
      if (!selfClose) {
        // Basic check for unclosed quote parity in attributes.
        const doubleQuotes = (attrs.match(/"/g) || []).length;
        const singleQuotes = (attrs.match(/'/g) || []).length;
        if (doubleQuotes % 2 !== 0 && singleQuotes % 2 !== 0) {
          errors.push(`${filePath}: malformed attribute quoting in <${tagName}>`);
        }
        stack.push(tagName);
      }
    }
  }

  if (rootTag !== 'svg') {
    errors.push(`${filePath}: root element must be <svg>, found <${rootTag ?? 'none'}>`);
  }
  if (stack.length > 0) {
    errors.push(`${filePath}: unclosed tag(s): ${stack.map((t) => `<${t}>`).join(', ')}`);
  }

  return errors;
}

const args = process.argv.slice(2);
const targets =
  args.length > 0
    ? args
    : readdirSync(DEFAULT_DIR)
        .filter((name) => name.toLowerCase().endsWith('.svg'))
        .sort()
        .map((name) => join(DEFAULT_DIR, name));

const allErrors = [];
for (const filePath of targets) {
  const source = readFileSync(filePath, 'utf8');
  allErrors.push(...validateSvgMarkup(source, filePath));
}

if (allErrors.length > 0) {
  for (const err of allErrors) {
    console.error(err);
  }
  console.error(`FAILED: ${allErrors.length} SVG hygiene error(s) across ${targets.length} file(s).`);
  process.exit(1);
}

console.log(`OK: Checked ${targets.length} SVG file(s) with 0 errors.`);
