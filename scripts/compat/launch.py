#!/usr/bin/env python3
"""실제 포지 / Cleanroom 1.12.2 클라이언트를 내려받고 실행 인자 파일을 만든다. run_client.sh가 부른다.

usage: launch.py CACHE_DIR INSTALLER RUN_DIR ARGS_FILE [jvm args...] -- [game args...]
INSTALLER는 포지나 Cleanroom 설치 프로그램의 파일 경로 또는 주소. 소리 파일은 받지 않는다.
"""
import concurrent.futures
import json
import os
import re
import sys
import time
import urllib.request
import zipfile

MANIFEST = 'https://piston-meta.mojang.com/mc/game/version_manifest_v2.json'
ASSETS = 'https://resources.download.minecraft.net/'
RETRIES = 4


def fetch(url, target):
    """이미 받은 파일은 건너뛴다"""
    if os.path.exists(target) and os.path.getsize(target) > 0:
        return target
    os.makedirs(os.path.dirname(target), exist_ok=True)
    request = urllib.request.Request(url, headers={'User-Agent': 'curl/8'})
    for attempt in range(RETRIES + 1):
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                data = response.read()
            with open(target + '.part', 'wb') as out:
                out.write(data)
            os.replace(target + '.part', target)
            return target
        except OSError as error:
            if attempt == RETRIES:
                raise RuntimeError(f'{url}: {error}') from error
            # 저장소가 요청 수를 제한하면(429) 점점 길게 쉬었다가 다시 시도한다
            time.sleep(5 * 2 ** attempt)


def allowed(rules):
    if not rules:
        return True
    result = False
    for rule in rules:
        os_rule = rule.get('os')
        if not os_rule or os_rule.get('name') == 'linux' and os_rule.get('arch', 'x64') in ('x64', 'x86_64'):
            result = rule['action'] == 'allow'
    return result


def maven_path(name):
    group, artifact, version, *classifier = name.split(':')
    return '/'.join([group.replace('.', '/'), artifact, version, '-'.join([artifact, version, *classifier]) + '.jar'])


def main():
    split = sys.argv.index('--')
    cache, installer, run_dir, args_file = sys.argv[1:5]
    jvm_args, game_args = sys.argv[5:split], sys.argv[split + 1:]

    if re.match('https?://', installer):
        installer = fetch(installer, os.path.join(cache, 'installers', installer.rsplit('/', 1)[-1]))
    loader = os.path.join(cache, 'loaders', os.path.basename(installer)[:-len('.jar')])
    natives = os.path.join(loader, 'natives')
    os.makedirs(natives, exist_ok=True)
    archive = zipfile.ZipFile(installer)
    version = json.loads(archive.read('version.json'))

    base_file = os.path.join(cache, '1.12.2.json')
    if not os.path.exists(base_file):
        with urllib.request.urlopen(MANIFEST, timeout=60) as response:
            versions = json.load(response)['versions']
        fetch(next(v['url'] for v in versions if v['id'] == '1.12.2'), base_file)
    with open(base_file, encoding='utf8') as file:
        base = json.load(file)

    # 포지는 바닐라 목록을 이어받고, Cleanroom은 모든 라이브러리를 직접 적는다
    libraries = version['libraries'] + (base['libraries'] if version.get('inheritsFrom') else [])
    classpath, native_jars, downloads, seen = [], [], [], set()
    for library in libraries:
        if not allowed(library.get('rules')):
            continue
        files = library.get('downloads', {})
        artifact = files.get('artifact')
        if artifact:
            path = artifact.get('path') or maven_path(library['name'])
            # 포지의 라이브러리가 바닐라보다 먼저 온다. 같은 라이브러리의 다른 파일(네이티브)은 남긴다
            key = (':'.join(library['name'].split(':')[:2]), 'natives' in path)
            target = os.path.join(cache, 'libraries', path)
            if version.get('inheritsFrom') and key in seen:
                artifact = None
            else:
                seen.add(key)
                if artifact.get('url'):
                    downloads.append((artifact['url'], target))
                elif not os.path.exists(target):
                    os.makedirs(os.path.dirname(target), exist_ok=True)
                    with open(target, 'wb') as out:
                        out.write(archive.read('maven/' + path))
                if target not in classpath:
                    classpath.append(target)
                if 'natives' in path:
                    native_jars.append(target)
        native = files.get('classifiers', {}).get(library.get('natives', {}).get('linux'))
        if native:
            target = os.path.join(cache, 'libraries', 'natives', native['url'].rsplit('/', 1)[-1])
            downloads.append((native['url'], target))
            native_jars.append(target)
    client = os.path.join(cache, '1.12.2.jar')
    downloads.append((base['downloads']['client']['url'], client))

    assets = os.path.join(cache, 'assets')
    index = base['assetIndex']
    with open(fetch(index['url'], os.path.join(assets, 'indexes', index['id'] + '.json')), encoding='utf8') as file:
        for name, item in json.load(file)['objects'].items():
            if '/sounds/' not in name:
                path = item['hash'][:2] + '/' + item['hash']
                downloads.append((ASSETS + path, os.path.join(assets, 'objects', path)))
    with concurrent.futures.ThreadPoolExecutor(8) as pool:
        list(pool.map(lambda job: fetch(*job), downloads))

    for path in native_jars:
        with zipfile.ZipFile(path) as jar:
            for name in jar.namelist():
                target = os.path.join(natives, os.path.basename(name))
                if name.endswith('.so') and not os.path.exists(target):
                    with open(target, 'wb') as out:
                        out.write(jar.read(name))

    values = {
        'auth_player_name': 'Tester', 'version_name': '1.12.2', 'game_directory': run_dir, 'assets_root': assets,
        'assets_index_name': index['id'], 'auth_uuid': '0' * 31 + '1', 'auth_access_token': '0', 'user_type': 'legacy',
    }
    arguments = [re.sub(r'\$\{(\w+)}', lambda m: values[m[1]], argument) for argument in version['minecraftArguments'].split(' ')]
    command = [f'-Djava.library.path={natives}', f'-Dorg.lwjgl.librarypath={natives}', *jvm_args,
               '-cp', ':'.join(classpath + [client]), version['mainClass'], *arguments, *game_args]
    with open(args_file, 'w', encoding='utf8') as file:
        file.write('\n'.join(command))


if __name__ == '__main__':
    main()
