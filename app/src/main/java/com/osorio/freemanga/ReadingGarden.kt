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
private data class Branch(val start:Offset,val delta:Offset,val curve:Float,val width:Float,val birth:Float,val duration:Float)
private data class Leaf(val center:Offset,val birth:Float,val radius:Float,val angle:Float,val tone:Int)
private data class TreeGeometry(val branches:List<Branch>,val leaves:List<Leaf>)

private fun treeGeometry(index:Int,cycle:Int):TreeGeometry{
    val s=gardenSpecies[index];val random=Random(4317+cycle*127+index*23)
    val branches=ArrayList<Branch>();val leaves=ArrayList<Leaf>()
    fun point(b:Branch,t:Float):Offset{
        val normal=Offset(-b.delta.y,b.delta.x)
        return b.start+b.delta*t+normal*(b.curve*sin(PI.toFloat()*t))
    }
    fun grow(start:Offset,length:Float,angle:Float,width:Float,depth:Int,birth:Float){
        val delta=Offset(sin(angle)*length,if(depth>=2&&s.droop>0.5f)length*s.droop*.75f else -cos(angle)*length)
        val duration=if(depth==0).38f else .18f-depth*.015f
        val b=Branch(start,delta,(random.nextFloat()-.5f)*s.bend,width,birth,duration)
        branches.add(b)
        if(depth>=3){
            repeat(if(s.conifer)5 else 6){
                val t=.45f+random.nextFloat()*.55f
                val c=point(b,t)+Offset((random.nextFloat()-.5f)*.10f,(random.nextFloat()-.5f)*.09f)
                leaves.add(Leaf(c,(birth+duration*t+.02f).coerceAtMost(.89f),
                    (.035f+random.nextFloat()*.035f)*s.leafSize,random.nextFloat()*180f,random.nextInt(2)))
            }
            return
        }
        val count=if(depth==0)5 else if(depth==1)3 else 2
        repeat(count){j->
            val attach=if(depth==0).42f+.54f*j/(count-1) else .46f+.52f*j/(count-1)
            val sign=if(j%2==0)-1f else 1f
            val opening=(if(depth==0).65f else .39f)*s.spread
            val childAngle=(angle*.62f+sign*(opening+random.nextFloat()*.32f)+sign*s.droop*.25f)
                .coerceIn(-1.48f,1.48f)
            val taper=if(s.conifer&&depth==0)1f-j*.13f else 1f
            val len=length*(if(depth==0).52f else .62f)*taper*(.83f+random.nextFloat()*.28f)
            val childBirth=birth+duration*attach
            grow(point(b,attach),len,childAngle,width*(if(depth==0).42f else .53f),depth+1,childBirth)
        }
    }
    grow(Offset(.50f,.91f),.44f*s.reach,0f,.041f,0,.015f)
    return TreeGeometry(branches,leaves)
}
private fun DrawScope.drawTree(tree:TreeGeometry,species:TreeSpecies,growth:Float){
    val extent=minOf(size.width,size.height)
    val offset=Offset((size.width-extent)/2,(size.height-extent)/2)
    fun xy(p:Offset)=offset+p*extent
    // Branches are sampled continuous curves, with a moving tip and increasing thickness.
    for(b in tree.branches){
        val p=((growth-b.birth)/b.duration).coerceIn(0f,1f)
        if(p<=0f)continue
        val path=Path().apply{val first=xy(b.start);moveTo(first.x,first.y)}
        val normal=Offset(-b.delta.y,b.delta.x)
        repeat(12){i->
            val t=p*(i+1)/12f
            val v=xy(b.start+b.delta*t+normal*(b.curve*sin(PI.toFloat()*t)))
            path.lineTo(v.x,v.y)
        }
        drawPath(path,species.bark,style=Stroke(width=max(.7f,b.width*extent*(.35f+.65f*p)),cap=StrokeCap.Round))
    }
    for(l in tree.leaves){
        val p=((growth-l.birth)/.11f).coerceIn(0f,1f)
        if(p<=0f)continue
        val c=xy(l.center)
        val radius=l.radius*extent*p
        rotate(l.angle,c){
            drawOval(species.foliage[l.tone],topLeft=Offset(c.x-radius,c.y-radius*.66f),
                size=Size(radius*2,radius*1.32f))
        }
    }
    if(growth<.05f){
        drawOval(species.bark,topLeft=xy(Offset(.485f,.897f)),size=Size(extent*.03f,extent*.025f))
    }
}
@Composable private fun TreeVector(index:Int,cycle:Int,growth:Float,modifier:Modifier){
    val geometry=remember(index,cycle){treeGeometry(index,cycle)}
    Canvas(modifier){drawTree(geometry,gardenSpecies[index],growth)}
}
@Composable internal fun GardenHero(garden:GardenProgress,modifier:Modifier=Modifier){
    val theme=LocalReaderTheme.current
    Box(modifier){
        Canvas(Modifier.fillMaxSize()){
            // One organic silhouette; the central cover overlaps its lower boundary.
            val w=size.width;val h=size.height
            val wave=Path().apply{
                moveTo(0f,0f);lineTo(w,0f);lineTo(w,h*.73f)
                cubicTo(w*.85f,h*.90f,w*.70f,h*.63f,w*.53f,h*.80f)
                cubicTo(w*.32f,h*.98f,w*.17f,h*.76f,0f,h*.87f);close()
            }
            drawPath(wave,Brush.verticalGradient(listOf(theme.paper,theme.accent.copy(alpha=.18f))))
            drawCircle(theme.colors[2].copy(alpha=.13f),radius=w*.13f,center=Offset(w*.77f,h*.22f))
            val hill=Path().apply{
                moveTo(0f,h*.68f);quadraticBezierTo(w*.21f,h*.48f,w*.48f,h*.72f)
                quadraticBezierTo(w*.80f,h*.88f,w,h*.61f);lineTo(w,h*.73f)
                cubicTo(w*.85f,h*.90f,w*.70f,h*.63f,w*.53f,h*.80f)
                cubicTo(w*.32f,h*.98f,w*.17f,h*.76f,0f,h*.87f);close()
            }
            drawPath(hill,theme.accent.copy(alpha=.12f))
        }
        key(garden.grown){
            val animated by animateFloatAsState(garden.fraction,tween(900),label="procedural tree growth")
            TreeVector(garden.species,garden.grown,animated,Modifier.fillMaxWidth().height(205.dp).align(Alignment.TopCenter))
        }
        Column(Modifier.align(Alignment.TopStart).padding(12.dp)){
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
