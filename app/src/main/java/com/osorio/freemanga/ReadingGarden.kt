package com.osorio.freemanga

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlin.math.*
import kotlin.random.Random

internal const val TREE_CYCLE_UNITS=12.0
internal data class GardenProgress(val grown:Int,val fraction:Float){
    val species:Int get()=grown%gardenSpecies.size
    companion object{
        fun from(units:Double):GardenProgress{
            val safe=if(units.isFinite())units.coerceIn(0.0,1200000.0)else 0.0
            val cycle=(safe/TREE_CYCLE_UNITS).toInt()
            return GardenProgress(cycle,((safe-cycle*TREE_CYCLE_UNITS)/TREE_CYCLE_UNITS).toFloat().coerceIn(0f,1f))
        }
    }
}

internal data class TreeSpecies(val name:String,val bark:Color,val foliage:List<Color>,val spread:Float,
    val reach:Float,val bend:Float,val droop:Float,val leafSize:Float,val conifer:Boolean=false)
internal val gardenSpecies=listOf(
    TreeSpecies("Roble",Color(0xFF80604C),listOf(Color(0xFF567B47),Color(0xFF91B36C)),.84f,.95f,.18f,0f,.90f),
    TreeSpecies("Cerezo",Color(0xFF856058),listOf(Color(0xFFE6A4B3),Color(0xFFF8D6DD)),.96f,.85f,.22f,0f,.83f),
    TreeSpecies("Pino",Color(0xFF6C5146),listOf(Color(0xFF386A55),Color(0xFF69937C)),.67f,1.08f,.04f,0f,.66f,true),
    TreeSpecies("Sauce",Color(0xFF877052),listOf(Color(0xFF7C9A53),Color(0xFFB2C77B)),1.03f,.88f,.22f,.77f,.62f),
    TreeSpecies("Arce",Color(0xFF845748),listOf(Color(0xFFBD6950),Color(0xFFE2A258)),.91f,.96f,.20f,0f,.83f),
    TreeSpecies("Abedul",Color(0xFFBCAEA0),listOf(Color(0xFF96AF62),Color(0xFFD1D996)),.61f,1.07f,.11f,.07f,.56f),
    TreeSpecies("Jacarandá",Color(0xFF77616A),listOf(Color(0xFF8D7CB7),Color(0xFFC7AEDC)),.96f,.88f,.22f,.04f,.79f),
    TreeSpecies("Olivar",Color(0xFF857969),listOf(Color(0xFF768C72),Color(0xFFBBC49B)),1.02f,.71f,.40f,0f,.66f),
    TreeSpecies("Acacia",Color(0xFF846547),listOf(Color(0xFF91A65E),Color(0xFFD9BE63)),1.18f,.82f,.26f,0f,.72f),
    TreeSpecies("Secuoya",Color(0xFF955D49),listOf(Color(0xFF426B52),Color(0xFF7F9F70)),.56f,1.15f,.04f,0f,.66f,true)
)
// The same irregular, overlapping crown lobes as the approved vector sketches.
 // Coordinates use a 300x300 design grid, independent of screen size.
private data class Crown(val x:Float,val y:Float,val rx:Float,val ry:Float)
private fun crowns(vararg v:Int)=v.toList().chunked(4).map{Crown(it[0].toFloat(),it[1].toFloat(),it[2].toFloat(),it[3].toFloat())}
private val crownModels=listOf(
    crowns(85,102,42,37,116,65,47,35,168,58,43,35,211,92,43,40,215,134,40,37,166,144,50,45,103,144,46,41,151,102,55,42),
    crowns(128,52,34,30,170,61,35,33,104,92,37,36,195,96,38,35,92,137,39,41,206,140,37,38,145,151,51,42,153,105,47,46),
    crowns(150,35,16,26,150,73,30,23,150,109,43,24,150,145,56,25,150,177,71,26),
    crowns(72,87,42,26,110,58,45,31,165,51,48,33,213,70,45,30,242,104,31,44,190,119,50,48,126,115,52,44,78,132,34,44),
    crowns(150,53,37,32,111,77,39,36,191,81,42,36,85,120,42,37,215,126,42,35,137,130,49,48,177,135,42,43,150,95,49,44),
    crowns(87,75,33,25,127,63,39,28,174,66,38,26,213,82,31,30,84,118,35,36,128,106,38,30,177,112,36,29,218,126,28,32,100,145,30,25,196,147,32,22),
    crowns(72,87,42,26,110,58,45,31,165,51,48,33,213,70,45,30,242,104,31,32,190,119,50,32,126,115,52,33,78,132,34,28),
    crowns(65,101,37,24,103,74,39,25,155,65,43,28,200,81,40,27,234,112,31,22,81,138,45,25,132,117,46,25,187,125,39,27,231,155,30,21,154,153,38,20),
    crowns(46,155,36,25,77,124,42,32,118,105,43,33,165,104,48,36,210,121,44,31,250,155,37,26,200,155,45,29,112,150,57,27,153,139,50,30),
    crowns(150,36,21,30,132,75,24,30,168,76,24,34,116,113,30,34,184,115,30,33,111,153,34,38,186,154,34,36,151,146,39,48,151,102,34,41)
)
private data class Limb(val start:Offset,val end:Offset,val width:Float,val bend:Float,val birth:Float,val duration:Float)
private data class LeafPatch(val path:Path,val center:Offset,val tone:Int,val birth:Float,val phase:Float)
private data class DriftingLeaf(val origin:Offset,val radius:Float,val phase:Float,val speed:Float,val tone:Int)
private data class TreeGeometry(val limbs:List<Limb>,val patches:List<LeafPatch>,val drifting:List<DriftingLeaf>)
private fun leafPath(path:Path,x:Float,y:Float,r:Float,angle:Float,ratio:Float){
    val ux=cos(angle)*r;val uy=sin(angle)*r
    val vx=-uy*ratio;val vy=ux*ratio
    path.moveTo(x-ux,y-uy)
    path.quadraticBezierTo(x+vx,y+vy,x+ux,y+uy)
    path.quadraticBezierTo(x-vx,y-vy,x-ux,y-uy);path.close()
}
private fun treeGeometry(index:Int,cycle:Int):TreeGeometry{
    val species=gardenSpecies[index];val rng=Random(4317+cycle*127+index*23)
    val limbs=ArrayList<Limb>();val patches=ArrayList<LeafPatch>();val drifting=ArrayList<DriftingLeaf>()
    fun rand(a:Float,b:Float)=a+(b-a)*rng.nextFloat()
    val crown=crownModels[index]
    val top=if(species.conifer)42f else if(index==8)148f else 125f
    val trunkWidth=if(species.conifer)13f else if(index==5)9f else 15f
    limbs+=Limb(Offset(150f,270f),Offset(150f,top),trunkWidth,rand(-5f,5f),.01f,.40f)
    for((k,c) in crown.withIndex()){
        val fromY=if(species.conifer)(c.y+32f).coerceIn(top+10f,226f) else top+rand(18f,46f)
        val start=Offset(150f,fromY)
        val end=Offset(c.x+rand(-c.rx*.13f,c.rx*.13f),c.y+rand(-3f,10f))
        val birth=(.01f+.40f*(270f-fromY)/(270f-top)).coerceIn(.13f,.39f)
        val limb=Limb(start,end,trunkWidth*rand(.30f,.55f),rand(-10f,10f),birth,.25f)
        limbs+=limb
        val mid=limb.start+(limb.end-limb.start)*.58f
        repeat(4){
            val a=rand(0f,2f*PI.toFloat())
            val tip=Offset(c.x+cos(a)*c.rx*.70f,c.y+sin(a)*c.ry*.70f)
            limbs+=Limb(mid,tip,rand(1.5f,3f),rand(-5f,5f),birth+.145f,.18f)
        }
        // Dense micro-clusters, not oversized ovals. Group vector paths by growth phase
        // and color so a mature canopy needs only a few dozen draw calls.
        val groups=Array(8){Path()}
        repeat((c.rx*c.ry/25f).toInt().coerceAtLeast(18)){j->
            val a=rand(0f,2f*PI.toFloat());val d=sqrt(rng.nextFloat())
            val wobble=1f+.11f*sin(5f*a+k)+.08f*cos(9f*a+k*.8f)
            val mx=c.x+cos(a)*c.rx*d*wobble;val my=c.y+sin(a)*c.ry*d*wobble
            if(rng.nextFloat()>.07f){
                repeat(9){
                    val aa=rand(0f,2f*PI.toFloat());val dd=sqrt(rng.nextFloat())*rand(4f,9f)
                    val r=rand(2.6f,5.7f)*(if(species.conifer).68f else if(index==5).82f else 1f)
                    leafPath(groups[(j%4)*2+rng.nextInt(2)],mx+cos(aa)*dd,my+sin(aa)*dd,r,
                        rand(0f,2f*PI.toFloat()),if(species.conifer).38f else rand(.65f,1.1f))
                }
            }
        }
        groups.forEachIndexed{i,path->patches+=LeafPatch(path,Offset(c.x,c.y),i%2,
            .34f+(i/2)*.135f+rand(0f,.045f),rand(0f,6.28f))}
        repeat(2){drifting+=DriftingLeaf(Offset(c.x+rand(-c.rx*.65f,c.rx*.65f),c.y+rand(-c.ry*.4f,c.ry*.6f)),
            rand(1.8f,3.5f),rand(0f,1f),rand(.07f,.13f),rng.nextInt(2))}
    }
    return TreeGeometry(limbs,patches,drifting)
}
private fun DrawScope.drawTree(tree:TreeGeometry,species:TreeSpecies,growth:Float,time:Float){
    val extent=minOf(size.width,size.height)
    if(extent<=0f)return
    val unit=extent/300f
    withTransform({
        translate((size.width-extent)/2f,(size.height-extent)/2f)
        scale(unit,unit,Offset.Zero)
    }){
        fun gust(y:Float)=sin(time*1.35f+y*.017f)*2.0f*(1f-y/300f)
        for(l in tree.limbs){
            val p=((growth-l.birth)/l.duration).coerceIn(0f,1f)
            if(p<=0f)continue
            val delta=l.end-l.start
            val normal=Offset(-delta.y,delta.x)/delta.getDistance().coerceAtLeast(1f)
            fun point(t:Float):Offset {
                val q=l.start+delta*t+normal*(l.bend*sin(PI.toFloat()*t))
                return q+Offset(gust(q.y)*t,0f)
            }
            val path=Path()
            val steps=12
            for(i in 0..steps){
                val t=p*i/steps;val q=point(t)+normal*(l.width*.5f*(1f-t*.89f)*(.4f+.6f*p))
                if(i==0)path.moveTo(q.x,q.y)else path.lineTo(q.x,q.y)
            }
            for(i in steps downTo 0){
                val t=p*i/steps;val q=point(t)-normal*(l.width*.5f*(1f-t*.89f)*(.4f+.6f*p))
                path.lineTo(q.x,q.y)
            }
            path.close();drawPath(path,species.bark)
        }
        // Ground flare and roots, visible even while the tree is a sapling.
        val roots=Path().apply{
            moveTo(150f-25f*growth,270f);quadraticBezierTo(146f,267f,147f,259f)
            lineTo(153f,259f);quadraticBezierTo(154f,267f,150f+25f*growth,270f);close()
        }
        drawPath(roots,species.bark)
        for(patch in tree.patches){
            val p=((growth-patch.birth)/.20f).coerceIn(0f,1f)
            if(p<=0f)continue
            val sway=gust(patch.center.y)+sin(time*1.8f+patch.phase)*.75f
            withTransform({translate(sway,0f);scale(p,p,patch.center)}){
                drawPath(patch.path,species.foliage[patch.tone],alpha=(p*2f).coerceAtMost(1f))
            }
        }
        if(growth>.40f&&time>0f){
            for(leaf in tree.drifting){
                val phase=(time*leaf.speed+leaf.phase)%1f
                // Sparse continuous falling leaves: gravity, gusts, flutter and fade.
                val y=leaf.origin.y+phase*(282f-leaf.origin.y)
                val x=leaf.origin.x+phase*74f+sin(phase*13f+leaf.phase*6f)*9f+gust(y)*2f
                val alpha=minOf(1f,phase*12f,(1f-phase)*7f)*((growth-.40f)/.25f).coerceIn(0f,1f)
                val path=Path();leafPath(path,x,y,leaf.radius,phase*14f+leaf.phase*6f,.65f)
                drawPath(path,species.foliage[leaf.tone],alpha=alpha)
            }
        }
    }
}
@Composable private fun TreeVector(index:Int,cycle:Int,growth:Float,modifier:Modifier,animated:Boolean=false){
    val geometry=remember(index,cycle){treeGeometry(index,cycle)}
    var time by remember(index,cycle){mutableFloatStateOf(0f)}
    LaunchedEffect(animated,index,cycle){
        if(animated){
            val start=withFrameNanos{it};var last=start
            while(true)withFrameNanos{now->
                if(now-last>=32_000_000L){time=(now-start)/1_000_000_000f;last=now}
            }
        }else time=0f
    }
    Canvas(modifier){drawTree(geometry,gardenSpecies[index],growth,time)}
}
@Composable internal fun GardenHero(garden:GardenProgress,modifier:Modifier=Modifier,animated:Boolean=true){
    val theme=LocalReaderTheme.current
    Box(modifier){
        Canvas(Modifier.fillMaxSize()){
            val w=size.width;val h=size.height
            if(w<=0f||h<=0f)return@Canvas
            // Full-bleed, transparent at both ends. The horizon has a soft organic
            // profile rather than a clipped, solid wave or a rectangular panel.
            drawRect(Brush.verticalGradient(0f to Color.Transparent,
                .30f to theme.paper.copy(alpha=.16f),.55f to theme.accent.copy(alpha=.075f),
                .82f to Color.Transparent,1f to Color.Transparent))
            val tint=theme.accent
            // Feather the contour across a broad vertical interval. Every layer is
            // continuous across the width; the final layer is fully inside the canvas.
            repeat(32){i->
                val t=i/31f
                val y=(t-.5f)*h*.36f
                val contour=Path().apply{
                    moveTo(0f,0f);lineTo(w,0f);lineTo(w,h*.73f+y)
                    cubicTo(w*.85f,h*.90f+y,w*.70f,h*.63f+y,w*.53f,h*.80f+y)
                    cubicTo(w*.32f,h*.98f+y,w*.17f,h*.76f+y,0f,h*.87f+y);close()
                }
                val a=.008f*(.45f+.55f*sin(PI.toFloat()*t))
                drawPath(contour,Brush.verticalGradient(0f to Color.Transparent,
                    .32f to Color.Transparent,.59f to tint.copy(alpha=a),
                    .80f to tint.copy(alpha=a*.64f),1f to Color.Transparent))
            }
        }
        key(garden.grown){
            val growth by animateFloatAsState(garden.fraction,tween(900),label="procedural tree growth")
            TreeVector(garden.species,garden.grown,growth,Modifier.fillMaxSize().padding(top=54.dp+WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),bottom=35.dp),animated)
        }
        Column(Modifier.align(Alignment.TopStart).padding(start=16.dp,top=61.dp+WindowInsets.statusBars.asPaddingValues().calculateTopPadding())){
            Text(tr("Tu jardín de lectura"),color=theme.ink,style=MaterialTheme.typography.labelLarge)
            Text(tr(gardenSpecies[garden.species].name)+" · "+(garden.fraction*100).toInt()+"%",color=theme.ink,
                style=MaterialTheme.typography.labelSmall)
        }
    }
}
@Composable internal fun GardenBadges(garden:GardenProgress){
    Text(tr("Árboles cultivados")+" · "+garden.grown,style=MaterialTheme.typography.titleMedium)
    LazyRow(horizontalArrangement=Arrangement.spacedBy(12.dp)){
        items(gardenSpecies.indices.toList()){i->
            val earned=garden.grown>i
            Column(Modifier.width(88.dp),horizontalAlignment=Alignment.CenterHorizontally){
                Box(Modifier.size(76.dp).background(MaterialTheme.colorScheme.secondaryContainer,CircleShape)){
                    TreeVector(i,i,if(earned)1f else .07f,Modifier.fillMaxSize().padding(4.dp))
                }
                Text(tr(gardenSpecies[i].name),style=MaterialTheme.typography.labelSmall)
                if(earned)Text("×"+((garden.grown-1-i)/gardenSpecies.size+1),style=MaterialTheme.typography.labelSmall)
            }
        }
    }
}
private data class Particle(val x:Float,val vx:Float,val vy:Float,val spin:Float,val angle:Float,val color:Int,val size:Float,val star:Boolean,val born:Float)
@Composable internal fun GardenCelebration(garden:GardenProgress,enabled:Boolean){
    val context=LocalContext.current
    val prefs=remember{context.getSharedPreferences("reading-garden",0)}
    var earned by remember{mutableIntStateOf(prefs.getInt("celebrated",0))}
    var celebration by remember{mutableIntStateOf(0)}
    LaunchedEffect(enabled,garden.grown){
        if(enabled&&garden.grown>earned&&celebration==0)celebration=garden.grown
    }
    if(celebration>0&&enabled){
        val current=celebration
        val idx=(current-1)%gardenSpecies.size
        val species=gardenSpecies[idx]
        val particles=remember(current){
            val rng=Random(current*711)
            List(110){i->
                val side=if(i%2==0)-1 else 1
                Particle(if(side<0).12f else .88f,(-side)*(.12f+rng.nextFloat()*.48f)+(rng.nextFloat()-.5f)*.12f,
                    -(.83f+rng.nextFloat()*.50f),(rng.nextFloat()-.5f)*800,rng.nextFloat()*360,i%5,
                    4f+rng.nextFloat()*5f,i%3==0,rng.nextFloat()*.27f)
            }
        }
        var time by remember(current){mutableFloatStateOf(0f)}
        fun finish(){
            earned=maxOf(earned,current);prefs.edit().putInt("celebrated",earned).apply();celebration=0
        }
        LaunchedEffect(current){
            val start=withFrameNanos{it}
            while(time<2.9f)withFrameNanos{time=(it-start)/1_000_000_000f}
            delay(450);finish()
        }
        Dialog(onDismissRequest={finish()},properties=DialogProperties(usePlatformDefaultWidth=false)){
            Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
                Column(horizontalAlignment=Alignment.CenterHorizontally){
                    TreeVector(idx,current-1,1f,Modifier.size(210.dp))
                    Text(tr("Insignia desbloqueada"),color=Color.White,style=MaterialTheme.typography.titleLarge)
                    Text(tr(species.name)+" · "+tr("Árbol adulto"),color=Color.White)
                }
                val colors=listOf(species.foliage[0],species.foliage[1],Color(0xFFFFD578),Color(0xFFFFF4D6),Color(0xFFEA9D82))
                Canvas(Modifier.fillMaxSize()){
                    particles.forEach{p->
                        val t=time-p.born
                        if(t<0f)return@forEach
                        val x=(p.x+p.vx*t)*size.width
                        val y=(1.03f+p.vy*t+.43f*t*t)*size.height
                        if(y>size.height+30||y< -40)return@forEach
                        val c=Offset(x,y);val s=p.size.dp.toPx()
                        rotate(p.angle+p.spin*t,c){
                            if(p.star){
                                val star=Path()
                                repeat(10){i->
                                    val a=-PI/2+i*PI/5
                                    val r=if(i%2==0)s else s*.42f
                                    val q=Offset(c.x+cos(a).toFloat()*r,c.y+sin(a).toFloat()*r)
                                    if(i==0)star.moveTo(q.x,q.y)else star.lineTo(q.x,q.y)
                                }
                                star.close();drawPath(star,colors[p.color])
                            }else drawRect(colors[p.color],Offset(x-s*.5f,y-s*.8f),Size(s,s*1.6f))
                        }
                    }
                }
            }
        }
    }
}
