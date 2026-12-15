"""Scan the main module and shader directory only. Run from the project root."""
import ctypes as c
import os, sys, tempfile
from pathlib import Path
root = Path(__file__).resolve().parent
sys.path.insert(0, str(root / 'scanner/dm/gfx/tools'))
os.environ.update(DM_GAME='0400F5802371E000', DM_GAMES_DIR=str(root/'draft'), J='1')
import shader_split as split
import nup
decoder = c.CDLL(str(root/'decoder/target/release/er_dcx.dll'))
decoder.decode.argtypes = [c.c_char_p, c.c_size_t, c.c_void_p, c.c_size_t]
decoder.decode.restype = c.c_bool
def kraken(data, size):
    if not 0 < size <= 1024**3:
        raise ValueError(f'Unexpected output size {size}')
    out = c.create_string_buffer(size)
    if not decoder.decode(bytes(data), len(data), out, size):
        raise ValueError('Kraken length or data error')
    return out.raw
split.oodle = kraken
package, = root.glob('*.nup')
image = nup.Nup(str(package))
base = image.default()
if f'{base.title_id:016X}' != os.environ['DM_GAME'] or base.version != 131072:
    raise ValueError('Unexpected game build')
profile = root/'draft'/os.environ['DM_GAME']
os.environ['DM_SPLIT_FILES'] = str(profile/'shader_files.tsv')
with tempfile.TemporaryDirectory() as temp:
    shaders = Path(temp)/'shader'
    shaders.mkdir()
    for name, key in image.children(dict(image.children(base.romfs))['shader']):
        if Path(name).name != name or not name.endswith('.dcx'):
            raise ValueError(name)
        data = image.read(key)
        print(name, data[40:44], flush=True)
        (shaders/name).write_bytes(data)
    sys.argv = ['shader_split.py', temp, str(package)+':base/exefs/main', str(root/'draft/package'),
                *[str(profile/(f+'.tsv')) for f in ('shader_map','shader_facts','shader_pairs','pso_pairs')]]
    split.main()
