package com.venice.pkgmerger
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import kotlin.math.sin

/** Full-only procedural 2D scenes: no 3D models and no generated images. */
class UniverseActionOverlay(context: Context, private val themeKey: () -> String) : View(context) {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val start=SystemClock.uptimeMillis()
    private val den=resources.displayMetrics.density
    private fun d(v:Float)=v*den
    private fun fill(c:Int){p.color=c;p.style=Paint.Style.FILL}
    private fun stroke(c:Int,w:Float=2f){p.color=c;p.style=Paint.Style.STROKE;p.strokeWidth=d(w);p.strokeCap=Paint.Cap.ROUND;p.strokeJoin=Paint.Join.ROUND}
    private fun line(c:Canvas,x:Float,y:Float,a:Float,b:Float,col:Int,sw:Float=3f){stroke(col,sw);c.drawLine(x,y,a,b,p)}
    private fun oval(c:Canvas,x:Float,y:Float,rx:Float,ry:Float,col:Int){fill(col);c.drawOval(RectF(x-rx,y-ry,x+rx,y+ry),p)}
    private fun box(c:Canvas,r:RectF,rad:Float,col:Int){fill(col);c.drawRoundRect(r,d(rad),d(rad),p)}
    override fun onDraw(c:Canvas){super.onDraw(c);val w=width.toFloat();val h=height.toFloat();if(w<=0||h<=0)return
        when(themeKey()){ "FORTNITE"->fortnite(c,w,h);"GOW"->godOfWar(c,w,h) };postInvalidateDelayed(40)
    }
    private fun tree(c:Canvas,x:Float,g:Float,s:Float,a:Int){
        fill(Color.argb(a,45,58,47));c.drawRect(x-d(2f)*s,g-d(25f)*s,x+d(2f)*s,g,p)
        for(i in 0..2){val top=g-d((34f+i*11f)*s);val half=d((14f-i*2f)*s)
            val path=Path().apply{moveTo(x,top);lineTo(x-half,top+d(22f)*s);lineTo(x+half,top+d(22f)*s);close()}
            fill(Color.argb(a,17,58,48));c.drawPath(path,p)}
    }
    private fun fighter(c:Canvas,x:Float,floor:Float,scale:Float,t:Float,body:Int,trim:Int,win:Boolean,down:Boolean){
        c.save();c.translate(x,floor);c.scale(scale,scale)
        if(down)c.rotate(78f)
        val bob=if(down)0f else sin(t*6.283f)*2.2f
        c.translate(0f,bob)
        // boots, articulated legs, armored torso
        box(c,RectF(-13f,-20f,-2f,-2f),3f,Color.rgb(31,37,42));box(c,RectF(3f,-20f,14f,-2f),3f,Color.rgb(31,37,42))
        line(c,-7f,-34f,-8f,-15f,body,7f);line(c,8f,-34f,9f,-15f,body,7f)
        box(c,RectF(-15f,-60f,15f,-28f),7f,body);box(c,RectF(-12f,-49f,12f,-32f),4f,Color.rgb(43,51,59))
        box(c,RectF(-16f,-36f,16f,-29f),2f,trim)
        box(c,RectF(-22f,-56f,-12f,-43f),4f,trim);box(c,RectF(12f,-56f,22f,-43f),4f,trim)
        val swing=if(win)-17f else sin(t*6.283f)*9f
        line(c,-17f,-52f,-25f,-39f+swing,body,7f);line(c,-25f,-39f+swing,-30f,-34f+swing,Color.DKGRAY,6f)
        line(c,17f,-52f,25f,-40f-swing,body,7f);line(c,25f,-40f-swing,30f,-35f-swing,Color.DKGRAY,6f)
        // helmet, visor and backpack
        oval(c,0f,-69f,11f,11f,Color.rgb(222,181,143))
        box(c,RectF(-13f,-79f,13f,-69f),5f,trim);box(c,RectF(-8f,-73f,8f,-69f),2f,Color.rgb(22,31,42))
        box(c,RectF(-21f,-55f,-15f,-39f),3f,Color.rgb(55,69,76))
        if(win){line(c,-7f,-54f,-23f,-80f,body,7f);line(c,7f,-54f,23f,-80f,body,7f)}
        c.restore()
    }
    private fun fortnite(c:Canvas,w:Float,h:Float){
        val t=((SystemClock.uptimeMillis()-start)%24000L)/24000f;val floor=h*.855f
        floatArrayOf(.035f,.105f,.205f,.295f,.79f,.875f,.955f).forEachIndexed{i,v->tree(c,w*v,floor+d(7f),.72f+(i%3)*.13f,130+(i%3)*18)}
        val build=((t-.12f)/.31f).coerceIn(0f,1f)
        if(t in .12f.. .56f||t>.91f){val l=w*.405f;val top=floor-h*.19f*build.coerceAtLeast(.25f);val r=l+w*.19f*build.coerceAtLeast(.25f)
            stroke(Color.argb(225,112,215,255),2f);c.drawRect(l,top,r,floor,p)
            for(i in 1..2)line(c,l,top+(floor-top)*i/3f,r,top+(floor-top)*i/3f,Color.argb(190,230,246,255),1.2f)
            line(c,(l+r)/2f,top,(l+r)/2f,floor,Color.argb(190,230,246,255),1.2f)
            if(build<.98f){fill(Color.argb(180,160,235,255));c.drawCircle(r,top,d(4f),p)}}
        val clash=t>.48f&&t<.79f;val won=t>=.79f
        val lx=w*.34f;val rx=w*.67f;val move=if(clash)sin(t*85f)*w*.025f else 0f
        fighter(c,lx+move,floor,1.05f,t,Color.rgb(224,135,58),Color.rgb(50,93,135),won,false)
        fighter(c,rx-move,floor,1.05f,t+.45f,Color.rgb(55,151,183),Color.rgb(38,57,79),false,won)
        if(clash){val x=(lx+rx)/2f;fill(Color.argb(220,255,235,155));c.drawCircle(x,floor-d(54f),d(8f+4f*sin(t*100f)),p)
            line(c,x-d(13f),floor-d(56f),x+d(13f),floor-d(48f),Color.WHITE,2f);line(c,x-d(10f),floor-d(42f),x+d(11f),floor-d(63f),Color.WHITE,2f)}
        if(won)for(i in 0..7){val a=i*.785f;line(c,lx,floor-d(111f),lx+sin(a)*d(20f),floor-d(111f)+sin(a+1.57f)*d(18f),Color.argb(210,255,213,88),2f)}
    }
    private fun godOfWar(c:Canvas,w:Float,h:Float){
        val t=((SystemClock.uptimeMillis()-start)%10000L)/10000f;val floor=h*.865f
        for(i in 0..32){val seed=i*41f;val x=(seed+t*w*(.18f+(i%5)*.045f))%w;val y=(seed*1.41f+t*h*(.32f+(i%4)*.08f))%(h*.76f)
            oval(c,x,y,d(1f+(i%3)*.45f),d(1f+(i%3)*.45f),Color.argb(120+(i%4)*24,225,238,245))}
        val x=w*.70f;val bob=sin(t*6.283f)*d(2f);c.save();c.translate(x,floor+bob)
        // Original 2D Kratos-inspired warrior: bald head, beard, red war paint, armor and axe.
        line(c,-d(7f),-d(29f),-d(17f),0f,Color.rgb(45,48,50),9f);line(c,d(7f),-d(29f),d(17f),0f,Color.rgb(45,48,50),9f)
        box(c,RectF(-d(18f),-d(40f),d(18f),-d(9f)),5f,Color.rgb(61,49,39))
        box(c,RectF(-d(23f),-d(91f),d(23f),-d(35f)),10f,Color.rgb(49,52,53))
        box(c,RectF(-d(27f),-d(86f),-d(11f),-d(65f)),6f,Color.rgb(104,91,72));box(c,RectF(d(11f),-d(86f),d(27f),-d(65f)),6f,Color.rgb(104,91,72))
        box(c,RectF(-d(19f),-d(45f),d(19f),-d(37f)),2f,Color.rgb(151,119,70))
        for(i in -1..1)box(c,RectF(d(i*10f-3f),-d(73f),d(i*10f+3f),-d(55f)),2f,Color.rgb(91,96,96))
        oval(c,0f,-d(106f),d(13f),d(15f),Color.rgb(205,183,158))
        val beard=Path().apply{moveTo(-d(12f),-d(104f));lineTo(-d(10f),-d(91f));lineTo(0f,-d(82f));lineTo(d(11f),-d(91f));lineTo(d(12f),-d(104f));close()}
        fill(Color.rgb(65,57,49));c.drawPath(beard,p)
        stroke(Color.rgb(160,43,42),3f);c.drawLine(-d(9f),-d(116f),d(8f),-d(94f),p)
        line(c,-d(20f),-d(83f),-d(34f),-d(52f),Color.rgb(202,177,150),9f)
        box(c,RectF(-d(39f),-d(62f),-d(29f),-d(44f)),3f,Color.rgb(72,77,79))
        val swing=sin(t*6.283f)*40f;c.save();c.rotate(swing,-d(25f),-d(75f))
        line(c,d(20f),-d(82f),d(40f),-d(104f),Color.rgb(202,177,150),9f)
        line(c,d(39f),-d(101f),d(70f),-d(127f),Color.rgb(117,126,130),4f)
        val blade=Path().apply{moveTo(d(66f),-d(130f));lineTo(d(83f),-d(132f));lineTo(d(76f),-d(111f));lineTo(d(62f),-d(116f));close()}
        fill(Color.rgb(196,211,216));c.drawPath(blade,p);line(c,d(36f),-d(99f),d(46f),-d(89f),Color.rgb(164,125,75),3f);c.restore();c.restore()
        if(t>.42f&&t<.54f){fill(Color.argb(155,225,244,255));c.drawCircle(x+d(74f),floor-d(120f),d(15f),p)}
    }
}
fun createUniverseOverlay(context:Context,themeKey:()->String):View?=UniverseActionOverlay(context,themeKey)
