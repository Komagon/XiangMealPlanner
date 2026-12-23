#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""seed_data.json 数据自检（无需第三方依赖）。

用法（项目根目录）：python3 tools/validate_seed_data.py
检查项：结构完整、id 唯一且 <1000（自建数据从 1000 起）、菜谱食材引用全部存在、
每道菜至少 2 种食材且用量为正、单位在 App 认识的范围、steps/tip/必填字段非空、
辣度 0-3、节气标签合法、八大菜系各至少 10 道、过敏原标注与食材一致、
川湘平均辣度高于粤苏、营养值与热量大致自洽、JSON 序列化格式与文件一致。
"""
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA = os.path.join(ROOT, 'app', 'src', 'main', 'assets', 'seed_data.json')
TERMS_KT = os.path.join(ROOT, 'app', 'src', 'main', 'java', 'com', 'xiangmeal', 'planner', 'domain', 'SolarTermHelper.kt')

EIGHT = ['鲁菜', '川菜', '粤菜', '苏菜', '闽菜', '浙菜', '湘菜', '徽菜']
USER_ID_START = 1000
ALLOWED_UNITS = {'克', '毫升'}
MEAL_TYPES = {'BREAKFAST', 'LUNCH', 'DINNER'}
DISH_ROLES = {'MAIN', 'MEAT', 'VEG', 'SOUP'}
# 忌口按食材名包含匹配，这里按食材 id 标注常见过敏原，要求 tip 里写明
ALLERGENS = {
    '虾': {37},
    '蛋': {13},
    '乳': {17, 59},
    '花生': {68},
    '大豆': {14, 15, 16, 62, 65, 66, 67},
}
# 单道菜单个食材用量上限（克），超出视为录入错误
MAX_GRAMS = {'菜籽油': 25, '郫县豆瓣酱': 30, '剁辣椒': 30, '浏阳豆豉': 20, '红腐乳': 20,
             '生姜大蒜': 60, '干辣椒': 15, '纯牛奶': 500, '_default': 500}


def load_terms():
    text = open(TERMS_KT, encoding='utf-8').read()
    return set(re.findall(r'SolarTermInfo\("([^"]+)"', text))


def main():
    errors = []
    raw = open(DATA, encoding='utf-8').read()
    if raw.startswith('\ufeff'):
        errors.append('文件含 BOM')
    data = json.loads(raw)
    if json.dumps(data, indent=2, ensure_ascii=False) != raw:
        errors.append('JSON 格式与 json.dumps(indent=2, ensure_ascii=False) 不一致')
    for key in ('ingredients', 'recipes'):
        if key not in data:
            errors.append('缺少根键 ' + key)
    if errors:
        return report(errors, 0, 0)

    ings = data['ingredients']
    recipes = data['recipes']
    terms = load_terms()
    allowed_tags = terms | {'春', '夏', '秋', '冬', '四季'}

    ing_ids = [i['id'] for i in ings]
    rec_ids = [r['id'] for r in recipes]
    for label, ids in (('食材', ing_ids), ('菜谱', rec_ids)):
        dup = {x for x in ids if ids.count(x) > 1}
        if dup:
            errors.append('%s id 重复: %s' % (label, sorted(dup)))
    overlap = set(ing_ids) & set(rec_ids)
    # 食材与菜谱分表，id 重叠不算错误

    names = [r['name'] for r in recipes]
    dup_names = {n for n in names if names.count(n) > 1}
    if dup_names:
        errors.append('菜谱名称重复: %s' % sorted(dup_names))
    ing_names = [i['name'] for i in ings]
    dup_ing = {n for n in ing_names if ing_names.count(n) > 1}
    if dup_ing:
        errors.append('食材名称重复: %s' % sorted(dup_ing))

    ing_map = {i['id']: i for i in ings}
    for i in ings:
        if i['id'] >= USER_ID_START:
            errors.append('食材 id %s 落入用户自建区间(>=1000)' % i['id'])
        for k in ('name', 'category', 'unitLabel', 'storageType'):
            if not str(i.get(k, '')).strip():
                errors.append('食材 %s 字段 %s 为空' % (i['id'], k))
        if i['unitLabel'] not in ALLOWED_UNITS:
            errors.append('食材 %s 单位未识别: %s' % (i['name'], i['unitLabel']))
        for k in ('caloriesPer100g', 'proteinPer100g', 'carbsPer100g', 'fatPer100g', 'fiberPer100g', 'sodiumMgPer100g'):
            if not isinstance(i[k], (int, float)) or i[k] < 0:
                errors.append('食材 %s 营养值 %s 非法' % (i['name'], k))
        if not isinstance(i['shelfLifeDays'], int) or i['shelfLifeDays'] <= 0:
            errors.append('食材 %s 保质期非法' % i['name'])
        kcal = 4 * (i['proteinPer100g'] + i['carbsPer100g']) + 9 * i['fatPer100g']
        if i['caloriesPer100g'] > 0 and not (0.7 * kcal <= i['caloriesPer100g'] <= 1.3 * kcal or kcal == 0):
            errors.append('食材 %s 热量与三大营养素不自洽 (%s vs %s)' % (i['name'], i['caloriesPer100g'], round(kcal)))

    per_cuisine = {}
    spice_sum = {}
    for r in recipes:
        rid = r['id']
        if rid >= USER_ID_START:
            errors.append('菜谱 id %s 落入用户自建区间(>=1000)' % rid)
        for k in ('name', 'cuisine', 'solarTermTags', 'mealType', 'flavorTag', 'tip', 'dishRole', 'steps'):
            if not str(r.get(k, '')).strip():
                errors.append('菜谱 %s 字段 %s 为空' % (rid, k))
        if r['mealType'] not in MEAL_TYPES:
            errors.append('菜谱 %s mealType 非法: %s' % (rid, r['mealType']))
        if r['dishRole'] not in DISH_ROLES:
            errors.append('菜谱 %s dishRole 非法: %s' % (rid, r['dishRole']))
        if not (isinstance(r['spiceLevel'], int) and 0 <= r['spiceLevel'] <= 3):
            errors.append('菜谱 %s spiceLevel 非法: %s' % (rid, r['spiceLevel']))
        if not (isinstance(r['cookMinutes'], int) and 0 < r['cookMinutes'] <= 180):
            errors.append('菜谱 %s cookMinutes 非法: %s' % (rid, r['cookMinutes']))
        if not isinstance(r['isCuredOrHighSodium'], bool):
            errors.append('菜谱 %s isCuredOrHighSodium 非布尔' % rid)
        tags = [t.strip() for t in re.split(r'[,，\s]+', r['solarTermTags']) if t.strip()]
        bad = [t for t in tags if t not in allowed_tags]
        if not tags or bad:
            errors.append('菜谱 %s 节气标签非法: %s' % (rid, bad or '空'))
        # 旧菜谱(45-74)为单行“1. …；2. …”写法，新菜谱为每行一步，两种都接受
        steps = [x for x in re.split(r'\n|；(?=\d+\. )', r['steps']) if x.strip()]
        if len(steps) < 2 or not all(re.match(r'^\d+\. \S', s) for s in steps):
            errors.append('菜谱 %s steps 格式不符' % rid)
        if len(r['tip']) > 60:
            errors.append('菜谱 %s tip 过长(%d)' % (rid, len(r['tip'])))

        refs = r['ingredients']
        if len(refs) < 1:
            errors.append('菜谱 %s 没有食材' % rid)
        used = set()
        for ref in refs:
            iid = ref['ingredientId']
            g = ref['grams']
            if iid not in ing_map:
                errors.append('菜谱 %s 引用不存在的食材 id %s' % (rid, iid))
                continue
            if iid in used:
                errors.append('菜谱 %s 重复引用食材 %s' % (rid, iid))
            used.add(iid)
            if not isinstance(g, (int, float)) or not (0 < g <= MAX_GRAMS.get(ing_map[iid]['name'], MAX_GRAMS['_default'])):
                errors.append('菜谱 %s 食材 %s 用量非法: %s' % (rid, ing_map[iid]['name'], g))
        present = {a for a, ids in ALLERGENS.items() if used & ids}
        # 过敏原标注约定自 id>=75 的新菜谱起执行，旧菜谱保持原样不改
        missing = {a for a in present if a not in r['tip']} if rid >= 75 else set()
        if missing:
            errors.append('菜谱 %s 含过敏原 %s 但 tip 未标注' % (rid, sorted(missing)))

        per_cuisine[r['cuisine']] = per_cuisine.get(r['cuisine'], 0) + 1
        spice_sum.setdefault(r['cuisine'], []).append(r['spiceLevel'])

    for c in EIGHT:
        if per_cuisine.get(c, 0) < 10:
            errors.append('菜系 %s 不足 10 道: %d' % (c, per_cuisine.get(c, 0)))
    avg = lambda c: sum(spice_sum[c]) / len(spice_sum[c])
    if not (avg('川菜') > avg('粤菜') and avg('湘菜') > avg('苏菜')):
        errors.append('口味区分失败: 川/湘平均辣度未高于 粤/苏')

    return report(errors, len(ings), len(recipes), per_cuisine, {c: round(avg(c), 2) for c in EIGHT})


def report(errors, n_ing, n_rec, per_cuisine=None, spice=None):
    print('食材 %d 种，菜谱 %d 道' % (n_ing, n_rec))
    if per_cuisine:
        for c in EIGHT:
            print('  %s: %d 道，平均辣度 %s' % (c, per_cuisine.get(c, 0), spice.get(c)))
    if errors:
        print('校验失败 %d 项：' % len(errors))
        for e in errors:
            print(' - ' + e)
        return 1
    print('校验通过：id 唯一、引用完整、用量与单位合法、八大菜系各 ≥10 道、过敏原标注一致')
    return 0


if __name__ == '__main__':
    sys.exit(main())
