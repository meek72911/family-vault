"""Structural and simplified measurement-model regression; not an Android emulator test."""
from pathlib import Path
import re
src = (Path(__file__).resolve().parent.parent / "src" / "Main.java").read_text()
bar = src.split("    void bar(boolean", 1)[1].split("    void page(", 1)[0]
grid = src.split("    void familyGrid(",1)[1].split("    void openSummary(",1)[0]
folder = src.split("    void folder(String personId,boolean saved,boolean newest,int expectedCount)",1)[1].split("    boolean validDocumentOwner(",1)[0]
preview = src.split("    void preview(String personId",1)[1].split("    void share(",1)[0]
checks=0
def check(condition, message):
    global checks
    assert condition, message
    checks+=1
# Android View#getDefaultSize on AT_MOST returns specSize, not suggested minimum.
def default_view_height(mode, size, minimum=0):
    return minimum if mode=="UNSPECIFIED" else size
# Recreate the screenshot's plain View WRAP_CONTENT vs a corrected zero-height filler.
for viewport in (480,600,720,960,1600):
    before=max(48,default_view_height("AT_MOST",viewport))
    after=max(48,default_view_height("EXACTLY",0))
    check(before==viewport,"old header swallowed available viewport")
    check((before-48)//2 >=216,"old centered back icon far below top")
    check(after==48,"corrected width-only spacer remains 48dp toolbar")
# All plain weighted Views must have exact finite height; text/layout children can wrap naturally.
check('if(settings)r.addView(new View(this),new LinearLayout.LayoutParams(0,0,1));' in bar,"toolbar spacer fixed")
check('body.addView(r,new LinearLayout.LayoutParams(-1,brand?-2:dp(48)));' in bar,"back-only toolbar fixed height")
check('r.addView(iconAction("back","Back",previous),new LinearLayout.LayoutParams(dp(48),dp(48)))' in bar,"back control finite")
check('View spacer=new View(this);r.addView(spacer,weight());' not in bar,"problematic raw spacer removed")
check('LinearLayout.LayoutParams filler=new LinearLayout.LayoutParams(0,0,1)' in grid,"grid filler finite")
check('r.addView(new View(this),filler)' in grid and 'else r.addView(new View(this),lp)' not in grid,"grid does not reuse wrap layout")
check('void gap(LinearLayout parent,int size)' in src and 'new LinearLayout.LayoutParams(1,dp(size))' in src,"vertical gaps finite")
check('new LinearLayout.LayoutParams(-1,0,1)' in src,"root ScrollView is weighted vertically")
check('screen.addView(body,new ScrollView.LayoutParams(-1,-2))' in src,"scroll child wraps")
check('bar(false,this::home,false)' in folder,"folder uses bounded back toolbar")
check('bar(false,()->folder(personId,false,true),false)' in preview,"preview uses bounded back toolbar")
check('heading("Documents ("+docs.size()+")",22,false)' in folder,"actual folder count displayed")
check(folder.index('append(body,documentCard(doc,false),9)') < folder.index('append(body,actionCard("Import document / photo"'),"actual document shown above import")
check('click(r,"Open "+doc.label()+", "+doc.person+", "+doc.date(),()->openSummary(doc));' in src,"real document tap")
check('void openSummary(DocumentSummary doc){preview(doc.personId,doc.id,0);}' in src,"tap routes exact document")
check('body.removeAllViews();navigation.removeAllViews();navigation.setVisibility(View.GONE);\n        // Drop the prior secret view before changing capture policy.\n        secretCapture=false;applyCapturePolicy();' in src,"protected secret removed before capture policy changes")
print(f"{checks} layout structural / measurement-model checks passed (not Android runtime)")
