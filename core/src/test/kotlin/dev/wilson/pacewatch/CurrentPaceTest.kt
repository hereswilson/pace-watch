package dev.wilson.pacewatch

import dev.wilson.pacewatch.domain.*
import org.junit.Test
import org.junit.Assert.*
class CurrentPaceTest {
 @Test fun smoothsSpeedAndRejectsOldOrStaleSamples(){
    val p=CurrentPace();p.add(1000,3.0);p.add(2000,6.0)
    assertTrue(p.speedAt(2000)!! in 3.1..5.9)
    val before=p.speedAt(2000);p.add(1500,100.0);assertEquals(before,p.speedAt(2000))
    assertNull(p.speedAt(8000));p.reset();assertNull(p.speedAt(8000))
 }
 @Test fun announcesSustainedDeviationAndRecoveryOnly(){
    val p=CurrentPace();var cue:String?=null
    for(t in 1000L..12000L step 1000){p.add(t,2.0);p.cue(t,0,2.5,3.0)?.let{cue=it}}
    assertEquals("Speed up",cue);cue=null
    for(t in 13000L..40000L step 1000){p.add(t,2.8);p.cue(t,0,2.5,3.0)?.let{cue=it}}
    assertEquals("Back on pace",cue)
    assertNull(p.cue(50000,0,2.5,3.0))
 }
 @Test fun sectionAverageResetsAndExcludesPause(){
    val plan=WorkoutPlan(org.json.JSONObject("""{"version":1,"title":"Test","steps":[{"title":"One","seconds":10},{"title":"Two","seconds":10}]}"""))
    val s=RunSession(1000,"Test",360,plan);s.metrics(30.0,3.0)
    assertEquals(3.0,s.sectionAverageSpeed(11000)!!,0.001);s.advanceStep(11000)
    assertNull(s.sectionAverageSpeed(11000));s.pause(12000);s.resume(22000);s.metrics(50.0,4.0)
    assertEquals(4.0,s.sectionAverageSpeed(26000)!!,0.001)
 }
}
