"""Stage a private dual-edition build from pinned upstream sources and release libraries."""
from pathlib import Path
import hashlib
import tempfile
import subprocess
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[2]
CACHE = ROOT / "draft"
APP = ROOT / "runtime/android/app"
REPO = "https://github.com/erickmendes22/Elden-Ring-Daedalus-Android"
REV = "3bbb7afd4fd05100832bd035f1299a67ea8f5ea3"
SDL = "829a65d769d935c4852f8159e964312c0957260a"
SHA = "4708339a20c6091b04dc0e3b4ae34f487433ab529ec4e778f4e2431864e0d3cd"
STAGE = CACHE / "dual-stage"
HOOKS = {"libhook_impl.so", "libmain_hook.so", "libfile_redirect_hook.so", "libgsl_alloc_hook.so"}

# The upstream APK supplies its renderer as a prebuilt ARM64 library. These are the
# UI-only changes to gpu/shim/bbport_overlay.cpp in REV. Keep the release APK intact.
GPU_SHA = "bb682ac43dbd266355583761680cd1e18f194a19e558616da643e4fcd22fdd81"


def elden_overlay(renderer):
    """Keep NotePresentedFrame, text entry and both native gamepad layouts."""
    if hashlib.sha256(renderer).hexdigest() != GPU_SHA:
        raise ValueError("Unrecognized PS4 renderer. Review overlay integration before upgrading.")
    out = bytearray(renderer)

    def edit(address, expected, replacement):
        # The executable PT_LOAD maps offset 0x9d0ab0 to VA 0x9d4ab0 in this release.
        pos = address - 0x4000
        if out[pos:pos+4] != expected.to_bytes(4, "little"):
            raise ValueError(f"Unexpected PS4 overlay instruction at {address:#x}")
        out[pos:pos+4] = replacement.to_bytes(4, "little")

    def jump(address, expected, target):
        edit(address, expected, 0x14000000 | ((target-address)//4))

    # HandleEvent: Android owns menu gestures and shortcuts. Continue forwarding
    # fingers to the gamepad. Leave unrelated SDL events and IME processing alone.
    edit(0xc7d0e4, 0x94002109, 0x2a1f03e0)  # AndroidTouch -> TouchAction::None
    jump(0xc7d134, 0x54000161, 0xc7d160)   # skip Insert toggle
    jump(0xc7d340, 0x54000281, 0xc7d390)   # skip native L3 + R3 toggle
    # Render: omit AndroidMenu, FpsCounter and AndroidMenuButton. In particular
    # the frame counter still updates even with the Android HUD switched off.
    edit(0xc7e728, 0x94001028, 0xd503201f)
    jump(0xc7e778, 0x5400a021, 0xc7fb7c)
    edit(0xc7fb9c, 0x94000a92, 0xd503201f)
    return bytes(out)


def source(name, url, rev, subdir):
    folder = CACHE / name
    git = ["git", "-C", str(folder)]
    if not folder.exists():
        subprocess.run(["git", "init", "-q", str(folder)], check=True)
    if subprocess.run(git + ["cat-file", "-e", rev], stderr=subprocess.DEVNULL).returncode:
        subprocess.run(git + ["fetch", "--depth=1", url, rev], check=True)
    # Read the pinned objects, independent of any local checkout edits.
    def read(path):
        return subprocess.check_output(git + ["show", rev + ":" + path])
    names = subprocess.check_output(git + ["ls-tree", "-r", "--name-only", rev, subdir]).decode().splitlines()
    return read, [p for p in names if p.endswith(".java")]

def change(text, old, new):
    if text.count(old) != 1:
        raise ValueError("Unexpected pinned Daedalus source around " + old[:54])
    return text.replace(old, new)


def adapt_preparation(java):
    # Launch Game is owned by Elden Native. An import or a first-time build
    # completes on Home. Only a subsequent explicit launch starts gameplay.
    java = change(java, 'new PkgInstaller(this,(active,message)->{busy=active;status(message);refresh();});',
                  'new PkgInstaller(this,(active,message)->{busy=active;status(message);refresh();},this::completeImport);')
    java = change(java, '            if (!p.isEmpty()) setFolder(p);\n            refresh();',
                  """            if (p.isEmpty() || busy) return;
            setFolder(p);
            refresh();
            if (new File(p).equals(new File(folder()))) completeImport();""")
    java = change(java, '    private void prepare(boolean thenPlay) {', '''    private void completeImport() {
        if (isFinishing() || isDestroyed() || busy) return;
        String issue = problems(folder());
        if (issue != null) { status(issue); return; }
        if (prepared()) returnHome();
        else prepare();
    }

    private void returnHome() {
        dev.nxnative.android.HomeEdition.publishReady(this, true);
        setResult(RESULT_OK);
        finish();
    }

    private void prepare() {
        if (busy) return;''')
    java = change(java, 'prepare(intent.getBooleanExtra("play", false));', 'prepare();')
    java = change(java, '            prepare(true);', '            prepare();')
    java = change(java, '                if (failure == null && thenPlay) play();',
                  """                if (failure == null) {
                    if (dir.equals(folder()) && prepared()) returnHome();
                    else status("The selected game changed or preparation was incomplete. Please try again.");
                }""")
    return java


def adapt_installer(java):
    # Use a separate success signal. Cancellation, progress and errors also
    # reach the status callback, and the text varies with the language.
    java = change(java, 'PkgInstaller(Activity a,State s){activity=a;state=s;}',
                  '''private final Runnable installed;
 PkgInstaller(Activity a,State s,Runnable installed){activity=a;state=s;this.installed=installed;}''')
    java = change(java, 'new Thread(()->{String message;', 'new Thread(()->{String message; boolean success=false;')
    java = change(java, 'message=installRing(pkg,dest);','message=installRing(pkg,dest); success=true;')
    java = change(java, '   running=false;stateOnUi(false,message);',
                  '''   running=false;stateOnUi(false,message);
   if(success)activity.runOnUiThread(installed);''')
    return java


def adapt_launcher(java):
    # Keep the runtime, import, driver and save handling from the pinned version.
    # Only change how the dual app presents the PS4 setup and validates a folder.
    start = java.index("        // Request before any game/storage action")
    java = java[:start] + java[java.index("        buildViews();", start):]
    java = change(java, 'text(titles,"DAEDALUS",11,true)', 'text(titles,"PLAYSTATION 4",11,true)')
    java = change(java, 'text(titles,"ELDEN RING",30,false)', 'text(titles,"ELDEN NATIVE",30,false)')
    java = change(java, 'private Button homeAccessButton;', 'private Button homeAccessButton, homeChoose, homePackage;')
    java = change(java, 'button(games,"Choose game folder",', 'homeChoose = button(games,"Choose game folder",')
    java = change(java, 'button(games,er("Install PKG","Instalar PKG"),', 'homePackage = button(games,er("Install PKG","Instalar PKG"),')
    java = change(java, "homeFolderInfo.setMaxLines(3);", "homeFolderInfo.setMaxLines(5);")
    java = change(java, '        games.addView(gameSelect);',
                  '''        games.addView(gameSelect);
        if (Ps4Platform.ISSUE != null) note(games, Ps4Platform.ISSUE);''')
    java = change(java, '            homeFolderInfo.setText(problem == null ? details : AppLanguage.text(problem));',
                  '''            if (problem != null && problem.equals(Ps4Platform.ISSUE))
                homeFolderInfo.setText("PS4 folder recognized. Title ID " + sfoValue(dir, "TITLE_ID"));
            else homeFolderInfo.setText(problem == null ? details : AppLanguage.text(problem));''')
    java = change(java, 'private Button accessButton, playButton;', 'private Button accessButton;')
    java = change(java, '        playButton = primaryButton(games, standalone ? "Play" : "CONTINUE ADVENTURE", v -> play());', '')
    java = change(java, '        playButton.setEnabled(problem == null && !busy);', '''        dev.nxnative.android.HomeEdition.publishReady(this, problem == null);
        homeChoose.setVisibility(access ? View.VISIBLE : View.GONE);
        homeChoose.setEnabled(!busy);
        homePackage.setVisibility(access ? View.VISIBLE : View.GONE);
        homePackage.setEnabled(!busy && Ps4Platform.ISSUE == null);
        homePackage.setAlpha(homePackage.isEnabled() ? 1f : .5f);
        if (!access) homeFolderInfo.setText(dev.nxnative.android.R.string.home_ps4_file_access);''')
    java = change(java, '        if (dir.isEmpty()) return "Choose the folder of your decrypted game.";',
                  '''        if (eldenRingApp()) {
            String issue = folderProblem(dir);
            return issue != null ? issue : Ps4Platform.ISSUE;
        }
        if (dir.isEmpty()) return "Choose the folder of your decrypted game.";''')
    java = change(java, '    private void setFolder(String path) {', '''    private String folderProblem(String path) {
        return Ps4Setup.folderProblem(path, MODULES, ELDEN_RING_WEB_API,
                dir -> sfoValue(dir, "TITLE_ID"));
    }

    private void setFolder(String path) {''')
    java = change(java, '        prefs.edit().putString("game_dir", path).apply();',
                  '''        String previous = folder();
        if (previous.equals(path)) return;
        if (!previous.isEmpty() && folderProblem(previous) == null) {
            String issue = folderProblem(path);
            if (issue != null) {
                if (pathEdit != null) pathEdit.setText(previous);
                new android.app.AlertDialog.Builder(this).setTitle("Kept your PS4 game folder")
                        .setMessage(issue).setPositiveButton(android.R.string.ok, null).show();
                return;
            }
        }
        prefs.edit().putString("game_dir", path).apply();''')
    java = change(java, '    private void installPkg(int mode) {', '''    private void installPkg(int mode) {
        if (Ps4Platform.ISSUE != null) {
            new android.app.AlertDialog.Builder(this).setTitle("PS4 unavailable")
                    .setMessage(Ps4Platform.ISSUE).setPositiveButton(android.R.string.ok, null).show();
            return;
        }''')
    # Keep the original Elden Native title screen. Daedalus supplies only the requested panel.
    start = java.index("        if (ring) {", java.index("LinearLayout launchArea = home;"))
    java = java[:start] + java[java.index("        LinearLayout games = card(", start):]
    java = change(java, 'import android.app.Activity;', 'import android.app.Activity;\nimport dev.nxnative.android.Ps4Panel;')
    java = change(java, '        if(savedInstanceState!=null)selectedPage=savedInstanceState.getInt("selected_page",0);',
                  '''        selectedPage=savedInstanceState == null ? -1 : savedInstanceState.getInt("selected_page",-1);
        Ps4Panel.watch(this);
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, () -> panel.back());''')
    java = change(java, '        if(Environment.isExternalStorageManager())handle(getIntent());else refresh();',
                  '''        if(Environment.isExternalStorageManager())handle(getIntent());else refresh();
        if (savedInstanceState == null && "play".equals(Ps4Panel.route(this)) && !busy
                && !getIntent().getBooleanExtra("play",false)) play();
        if (savedInstanceState == null && Environment.isExternalStorageManager()) {
            if ("folder".equals(Ps4Panel.route(this))) homeChoose.performClick();
            if ("package".equals(Ps4Panel.route(this)) && homePackage.isEnabled()) homePackage.performClick();
        }''')
    java = adapt_preparation(java)
    java = change(java, '            check(options,"60 FPS","elden_patch_60fps",true);',
                  """            erPatch(options,PatchRecipe.EldenEffect.SKIP_LOGOS,"Pular logotipos de abertura");
            check(options,"Widescreen (experimental)","elden_widescreen",false);
            note(options,"Match the render height to the screen on next launch. Keep Fullscreen off to preserve proportions.");
            check(options,"60 FPS","elden_patch_60fps",true);""")
    java = change(java, 'case DYNAMIC_SHADOWS:', 'case DYNAMIC_SHADOWS: case SKIP_LOGOS:')
    java = change(java, '        if (!standalone) resolution = UpscalePreset.input(upscale, chosenResolution());',
                  """        if (elden && prefs.getBoolean("elden_widescreen",false)) {
            android.graphics.Rect bounds = getWindowManager().getCurrentWindowMetrics().getBounds();
            resolution = Ps4Screen.renderSize(resolution,bounds.width(),bounds.height());
        }
        if (!standalone) resolution = UpscalePreset.input(upscale, chosenResolution());""")
    java = adapt_panels(adapt_controls(java))
    java = change(java, 'Documents/elden-ring-daedalus', 'Documents/Elden Native/PS4')
    java = change(java, '"Elden-Ring-"+System.currentTimeMillis()', '"Elden-Native-PS4-"+System.currentTimeMillis()')
    java = change(java, 'Backups include both versions.', 'PS4 saves only. Backups include the 1.00 and 1.17 profiles. Switch 2 saves are separate.')
    java = change(java, 'O backup inclui os saves da 1.00 e da 1.17.', 'O backup inclui os saves de PS4 da 1.00 e da 1.17. Os saves do Switch 2 ficam separados.')
    return java


def adapt_controls(java):
    start = java.index('            final String[] styles =', java.index('final String title = er("Control style"'))
    end = java.index('        text(root, "On-screen gamepad:"', start)
    java = java[:start] + """            final String[] styles = {"Mobile", er("Custom", "Personalizado"), er("Classic", "Clássico")};
            int[] current = {prefs.getBoolean("elden_mobile",true) ? 0 : "1".equals(iniGet("er_classic")) ? 2 : 1};
            Button style = button(root, title + "  ·  " + styles[current[0]], null);
            style.setOnClickListener(v -> new ExpeditionDialog(this).setTitle(title)
                .setSingleChoiceItems(styles, current[0], (dialog,n) -> {
                    current[0] = n;
                    prefs.edit().putBoolean("elden_mobile", n == 0).apply();
                    iniPut("er_classic", n == 2 ? "1" : "0");
                    style.setText(title + "  ·  " + styles[n]);
                    dialog.dismiss();
                }).setNegativeButton(er("Cancel","Cancelar"),null).show());
        }
""" + java[end:]
    java = change(java, '        String pad = iniGet("touch_pad");',
                  """        String pad = prefs.contains("elden_mobile") && prefs.getBoolean("elden_mobile",true)
                ? prefs.getString("touch_pad","auto") : iniGet("touch_pad");
        if (!prefs.contains("elden_mobile"))
            prefs.edit().putBoolean("elden_mobile",true)
                .putString("touch_pad",pad == null ? prefs.getString("touch_pad","auto") : pad).apply();""" )
    java = change(java, '        if (pad != null) iniPut("touch_pad", (String) pad.getTag());',
                  """        if (pad != null) {
            prefs.edit().putString("touch_pad", (String)pad.getTag()).apply();
            iniPut("touch_pad", prefs.getBoolean("elden_mobile",true) ? "0" : (String)pad.getTag());
        }""")
    return java


def adapt_panels(java):
    java = change(java, '        Intent i = new Intent(this, GameActivity.class);',
                  """        Intent i = new Intent(this, GameActivity.class);
        i.putExtra("name", "ELDEN RING");
        i.putExtra("title_id", sfoValue(folder(), "TITLE_ID"));
        i.putExtra("ps4_driver", driver().startsWith("pkg:") ? driver().substring(4) : "Turnip Elden Ring");
        i.putExtra("ps4_gpu", dev.nxnative.android.Ps4Overlay.gpu(this));""")
    java = change(java, 'append(showFps.isChecked()?1:0)', 'append(0)')
    # Keep the bundled license reader reachable from the shared About page.
    start = java.index('    private void eldenAbout(')
    end = java.index('    private void addEldenArt(', start)
    java = java[:start] + java[end:]
    # onCreate already runs refresh through handle or the no-permission path.
    java = change(java, '    private long gpuChip;', '    private boolean firstResume = true;\n    private long gpuChip;')
    java = change(java, '        refresh(); // back from permissions',
                  '        if (!firstResume) refresh(); // back from permissions\n        firstResume = false;')
    java = change(java, 'accent = 0xFFE5C47F;', 'accent = getColor(dev.nxnative.android.R.color.bn_accent);')
    java = change(java, 'muted = 0xFFB3C6BB;', 'muted = getColor(dev.nxnative.android.R.color.bn_text_2);')
    java = java.replace("setTextColor(0xFFF4EFDF)", "setTextColor(getColor(dev.nxnative.android.R.color.bn_text))")
    java = change(java, 'enabled?accent:0xFFB0AAA0', 'enabled?accent:muted')
    java = change(java, '    private int selectedPage;', """    private int selectedPage;
    private Ps4Panel panel;
    @Override public void onBackPressed() { panel.back(); }
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent key) {
        return (panel != null && panel.key(key)) || super.dispatchKeyEvent(key);
    }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) Ps4Window.apply(this);
    }""")
    java = change(java, 'state.putInt("selected_page",selectedPage);',
                  'state.putInt("selected_page",panel.selection());')
    java = change(java, 'final int y=pageScroll!=null?pageScroll.getScrollY():0;',
                  'selectedPage=panel.selection(); final int y=panel.scroll().getScrollY();')
    java = change(java, 'if(pageScroll!=null)state.putInt("page_scroll",pageScroll.getScrollY());',
                  'state.putInt("page_scroll",panel.scroll().getScrollY());')
    java = change(java, '        super.onResume();', '        super.onResume();\n        if (panel != null) panel.running(true);')
    java = change(java, '        monitor.stop();', '        if (panel != null) panel.running(false);\n        monitor.stop();')
    java = change(java, '        root = card(config, "CONTROLS");',
                  '        root = card(config, "CONTROLS"); LinearLayout controlCard = root;')
    java = change(java, '        parent.addView(c, lp);', '        Ps4Panel.styleCard(c,title); parent.addView(c, lp);')
    java = change(java, '        driverList.addView(drivers);',
                  '        Ps4Panel.driverChoice(driverList, drivers, AppLanguage.text("GPU driver"));')
    java = change(java, '        text(root, "On-screen gamepad:", 14, false);',
                  '        String touchPadLabel = AppLanguage.text("On-screen gamepad:");')
    java = change(java, '        root.addView(touchPad);', '        touchPad.setContentDescription(touchPadLabel); root.addView(touchPad);')
    start = java.index('        Button b = new Button(', java.index('    private Button button('))
    java = java[:start] + '        Button b = new Ps4Panel.Action(this);\n' + java[java.index('        b.setText(', start):]
    start = java.index('        int iconKind=', java.index('    private Button button('))
    end = java.index('        LinearLayout.LayoutParams lp', start)
    java = java[:start] + """        b.setAllCaps(false);
        b.setOnClickListener(l);
        Ps4Panel.styleButton(b);
""" + java[end:]
    start = java.index('        button(displayCard,"Performance HUD"')
    end = java.index('        LinearLayout languageCard=', start)
    java = java[:start] + """        String[] hudLabels = {AppLanguage.text("Minimal") + " · FPS", AppLanguage.text("Compact"), AppLanguage.text("Full")};
        String hudTitle = AppLanguage.text("HUD style") + " · ";
        Button hud = button(dev.nxnative.android.R.drawable.er_pulse, displayCard, hudTitle + hudLabels[hudMode()], null);
        hud.setOnClickListener(v -> new ExpeditionDialog(this).setTitle(AppLanguage.text("HUD style"))
                .setSingleChoiceItems(hudLabels, hudMode(), (dialog, which) -> {
                    iniPut("hud_mode", Integer.toString(which));
                    hud.setText(hudTitle + hudLabels[which]);
                    dialog.dismiss();
                }).setNegativeButton(AppLanguage.text("Cancel"), null).show());
""" + java[end:]
    java = change(java, '    private Button button(', """    private int hudMode() {
        try {
            int mode = Integer.parseInt(iniGet("hud_mode"));
            return mode >= 0 && mode <= 2 ? mode : 1;
        } catch (NumberFormatException e) { return 1; }
    }

    private Button button(""")
    # Assign icons at the call sites before the launcher translates their captions.
    for call, icon in [
        ('button(driverRow, ring ? er("Import ZIP"', 'er_folder'),
        ('button(driverRow, ring ? er("Download"', 'er_update'),
        ('button(driverRow, ring ? er("Remove"', 'er_clean'),
        ('button(options,er("Resolution"', 'ic_display'),
        ('button(detail,title+grassLabels', 'er_picture'),
        ('button(folder, "Use this path"', 'er_check'),
        ('button(games,er("Install PKG"', 'ic_add'),
        ('button(helpCard, "Export log"', 'er_log'),
        ('button(helpCard,AppLanguage.text("Advanced")', 'ic_tune'),
        ('button(savesCard,er("Export saves', 'er_send'),
        ('button(savesCard,er("Import saves', 'er_folder'),
    ]:
        java = change(java, call, call.replace("button(", "button(dev.nxnative.android.R.drawable." + icon + ", "))
    method = '    private Button button(LinearLayout parent, String s, View.OnClickListener l) {'
    java = change(java, method, """    private Button button(int icon, LinearLayout parent, String s, View.OnClickListener l) {
        Ps4Panel.Action action = (Ps4Panel.Action) button(parent, s, l);
        action.icon = icon;
        return action;
    }

""" + method)
    start = java.index('        String version=ring?')
    end = java.index('    private static String er(',start)
    java = java[:start] + """        dev.nxnative.android.AboutPage.add(this, about, this::showLicenses);
        styleChildren(shell);
        styleChildren(scroll);
        panel = new Ps4Panel(this,selectedPage,statusText,games,folder,languageCard,
                (LinearLayout)driverList.getParent(),controlCard,displayCard,patches,
                savesCard,helpCard,about,homePackage);
        pageScroll=panel.scroll();
        Ps4Window.apply(this);
    }

""" + java[end:]
    java = change(java,'extends android.app.AlertDialog.Builder {','extends Ps4Panel.Dialog {')
    start = java.index('            if (dialog.getWindow() != null)', java.index('class ExpeditionDialog'))
    java = java[:start] + java[java.index('            return dialog;', start):]
    java = change(java, '        if(LogExport.result(this,request,result,data))return;',
                  """        if(request == PICK_FOLDER && result != RESULT_OK && "folder".equals(Ps4Panel.route(this))) {
            finish();
            return;
        }
        if(LogExport.result(this,request,result,data))return;""")
    java = change(java, '        else setFolder(path);\n        refresh();',
                  """        else setFolder(path);
        refresh();
        if (path != null && path.equals(folder())) completeImport();""")
    return java


def stage():
    CACHE.mkdir(exist_ok=True)
    apk = CACHE / "daedalus-0.1.0.apk"
    # Keep the previous stage usable if a download, Git read or Java adaptation fails.
    with tempfile.TemporaryDirectory(dir=CACHE, prefix="dual-build-") as temp:
        scratch = Path(temp)
        candidate = apk if apk.exists() else scratch / apk.name
        if candidate != apk:
            urllib.request.urlretrieve(REPO + "/releases/download/0.1.0/Elden-Ring-Daedalus-0.1.0.apk",
                                       candidate)
        if hashlib.sha256(candidate.read_bytes()).hexdigest() != SHA:
            raise ValueError("Daedalus 0.1.0 APK digest mismatch")
        if candidate != apk:
            candidate.replace(apk)
        staged = scratch / "next"
        populate(staged, apk)
        previous = scratch / "previous"
        if STAGE.exists():
            if (STAGE.is_symlink() or STAGE.resolve() != CACHE.resolve() / STAGE.name
                    or not (STAGE / "assets/ps4/sources.txt").is_file()
                    or not (STAGE / "AndroidManifest.xml").is_file()):
                raise ValueError("Unexpected contents or path for dual stage")
            STAGE.rename(previous)
        try:
            staged.rename(STAGE)
        except OSError:
            if previous.exists():
                previous.rename(STAGE)
            raise
    return STAGE


def populate(staged, apk):
    game = "android/scripts/g2/game_app"
    sdl = "android-project/app/src/main/java"
    read, files = source("Daedalus", REPO + ".git", REV, game)
    sread, sfiles = source("SDL", "https://github.com/libsdl-org/SDL.git", SDL, sdl)

    def put(name, data):
        dest = staged / name
        dest.parent.mkdir(exist_ok=True, parents=True)
        dest.write_bytes(data)

    put("include/bbport_settings.h", read("gpu/shim/bbport_settings.h"))
    for name in sfiles:
        put("java/" + name[len(sdl)+1:], sread(name))
    put("assets/ps4/SDL-LICENSE.txt", sread("LICENSE.txt"))
    for name in ("LICENSE", "LICENSE.GPL-3.0"):
        put("assets/ps4/" + name, read(name))
    put("assets/ps4/sources.txt", (REPO + "/tree/" + REV + "\nhttps://github.com/libsdl-org/SDL/tree/" + SDL + "\nModified for Elden Native dual edition: storage, launcher and driver isolation.\n").encode())
    for name in files:
        if name.endswith("/EldenAot.java"):
            continue
        java = read(name).decode()
        java = java.replace('"com.daedalus.eldenring".equals(activity.getPackageName())', 'true')
        java = java.replace('"com.daedalus.eldenring".equals(getPackageName())', 'true')
        java = java.replace('case "com.daedalus.eldenring":', 'case "dev.eldennative.android": case "dev.eldennative.android.dual":')
        java = java.replace('getSharedPreferences("launcher"', 'getSharedPreferences("ps4_launcher"')
        if name.endswith("/PatchRecipe.java"):
            java = change(java, '    enum EldenEffect {', '''    enum EldenEffect {
        SKIP_LOGOS("elden_skip_logos", "Skip intro logos"),''')
            java = change(java, '                for (EldenWrite write : writes) {', '''                if (effects.contains(EldenEffect.SKIP_LOGOS)) {
                    long flag = IntroLogos.flag(f, imageAt, imageSize, base, update);
                    if (flag >= 0) writes.add(new EldenWrite(flag, "00", "01"));
                    else {
                        effects = new java.util.HashSet<>(effects);
                        effects.remove(EldenEffect.SKIP_LOGOS);
                        included.add("Intro logos unchanged (unrecognized startup code)");
                    }
                }
                for (EldenWrite write : writes) {''')
            java = change(java, 'if (!ELDEN_RESOLUTIONS.contains(width + "x" + height)) {',
                          'if (!Ps4Screen.supported(ELDEN_RESOLUTIONS,width,height)) {')
            java = change(java, 'width == 1280 ? "720p (Bachata Plus)"',
                          'width == 1280 && height == 720 ? "720p (Bachata Plus)"')
        if name.endswith("/PkgInstaller.java"):
            java = adapt_installer(java)
        if name.endswith("/Launcher.java"):
            java = adapt_launcher(java)
        if name.endswith("/GameActivity.java"):
            java = change(java, '    private boolean nativeLibrariesLoaded;',
                          '    private boolean nativeLibrariesLoaded;\n    private dev.nxnative.android.Ps4Touch mobileControls;')
            java = change(java, '    private dev.nxnative.android.Ps4Touch mobileControls;',
                          """    private dev.nxnative.android.Ps4Touch mobileControls;
    private dev.nxnative.android.Ps4Overlay overlay;
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        return (overlay != null && overlay.key(e)) || super.dispatchKeyEvent(e);
    }
    @Override public boolean dispatchGenericMotionEvent(android.view.MotionEvent e) {
        return (overlay != null && overlay.motion(e)) || super.dispatchGenericMotionEvent(e);
    }
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        return (overlay != null && overlay.touch(e)) || super.dispatchTouchEvent(e);
    }
    @Override public void onBackPressed() {
        if (overlay == null || !overlay.back()) super.onBackPressed();
    }""")
            java = change(java, '            createGame(savedInstanceState);',
                          """            createGame(savedInstanceState);
            if (!isFinishing() && nativeLibrariesLoaded && !mBrokenLibraries)
            {
                mobileControls = dev.nxnative.android.Ps4Touch.attach(this, mLayout);
                overlay = dev.nxnative.android.Ps4Overlay.attach(this, mLayout, mobileControls, this::quitGame);
            }""")
            java = change(java, '        super.onResume();',
                          '        super.onResume();\n        if (mobileControls != null) mobileControls.resume(); if (overlay != null) overlay.resume();')
            java = change(java, 'void onPause(){monitor.stop();',
                          'void onPause(){if (overlay != null) overlay.pause(); if (mobileControls != null) mobileControls.pause();monitor.stop();')
            java = change(java, 'File d = getExternalFilesDir(null);\n        return d != null ? d : getFilesDir();',
                          'return Ps4Environment.root(this);')
            java = change(java, 'new File(d, "home/.local/share").mkdirs();', 'Ps4Environment.prepare(new File(d));')
            java = change(java, 'super.loadLibraries();', 'Ps4Environment.syncNative();\n            super.loadLibraries();')
            start = java.index('            // The renderer keeps its pipeline cache')
            java = java[:start] + java[java.index('            Os.setenv("BB_UI_LANGUAGE"', start):]
            java = change(java, 'getApplicationInfo().nativeLibraryDir, true);', 'Ps4Hooks.dir(this), true);')
        if name.endswith("/Launcher.java"):
            java = change(java, 'File d = getExternalFilesDir(null);\n        files = d != null ? d : getFilesDir();',
                          'files = Ps4Environment.root(this);')
        if name.endswith("/LogExport.java"):
            java = change(java, 'File external = activity.getExternalFilesDir(null);\n  return external != null ? external : activity.getFilesDir();',
                          'return Ps4Environment.root(activity);')
        java = java.replace('if (eldenRingApp()) return "Elden Ring Daedalus";', 'if (eldenRingApp()) return "Elden Native · PS4";')
        java = java.replace('readAsset("licenses.txt")', 'readAsset("ps4/licenses.txt")')
        java = java.replace('getAssets().open("elden_landscape.webp")', 'getResources().openRawResource(dev.nxnative.android.R.drawable.er_home)')
        put("java/dev/unchartedg2/game/" + Path(name).name, java.encode())
    with zipfile.ZipFile(apk) as z:
        for name in z.namelist():
            if name.startswith("lib/arm64-v8a/") and name.endswith(".so"):
                lib = Path(name).name
                if lib in HOOKS:
                    lib = "libps4_" + lib[3:]
                data = z.read(name)
                put("jniLibs/arm64-v8a/" + lib, elden_overlay(data) if lib == "libbbgpu.so" else data)
            elif name in ("assets/translations.json", "assets/drivers/Turnip_V41_Elden_Ring_ER16_Profile_G8.zip"):
                put(name, z.read(name))
        put("assets/ps4/licenses.txt", z.read("assets/licenses.txt"))
    manifest = (APP / "src/main/AndroidManifest.xml").read_text(encoding="utf8")
    manifest = manifest.replace('android:extractNativeLibs="false"', 'android:extractNativeLibs="true"')
    start = manifest.index('        <activity\n            android:name=".MainActivity"')
    end = manifest.index('        </activity>', start) + len('        </activity>')
    entries = (APP / "src/dual/activities.xml").read_text(encoding="utf8")
    put("AndroidManifest.xml", (manifest[:end] + '\n' + entries + manifest[end:]).encode())


if __name__ == "__main__":
    print(stage())
