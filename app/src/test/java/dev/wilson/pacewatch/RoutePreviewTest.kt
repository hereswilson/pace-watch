package dev.wilson.pacewatch
import dev.wilson.pacewatch.domain.*
import org.junit.Test
import org.junit.Assert.*
class RoutePreviewTest {
    @Test fun boundedSamplingKeepsEndpointsAndDoesNotBridgeHiddenGaps(){
        val route=RouteReducer(10000,1000,20000000,emptyList(),20)
        for(i in 0 until 10000)route.add(1000+i*1000L+(if(i>=5000)30000 else 0),40.0+i*.00001,-88.0)
        val result=route.finish();assertTrue(result.points.size<=20);assertEquals(10000,result.recordedPoints);assertTrue(result.simplified);assertEquals(1,result.gaps)
        assertTrue(result.points.drop(1).any{it.breakBefore});assertEquals(1f,result.points.first().y,0.001f);assertEquals(0f,result.points.last().y,0.001f)
    }
    @Test fun pausesAndRejectedSamplesCreateBreaks(){
        val route=RouteReducer(6,1000,20000,listOf(RouteEvent(4000,false),RouteEvent(6000,true)),20)
        route.add(1000,40.0,-88.0);route.add(2000,40.01,-88.0);route.add(5000,40.02,-88.0);route.add(7000,40.03,-88.0);route.add(8000,Double.NaN,-88.0);route.add(9000,40.04,-88.0)
        val r=route.finish();assertEquals(4,r.recordedPoints);assertEquals(2,r.discardedPoints);assertEquals(2,r.gaps);assertTrue(r.points[2].breakBefore);assertTrue(r.points[3].breakBefore)
    }
    @Test fun datelineIsUnwrappedAndStationaryOrEmptyRoutesStayFinite(){
        val route=RouteReducer(3,1000,10000,emptyList(),20)
        route.add(1000,40.0,179.99);route.add(2000,40.0,-180.0);route.add(3000,40.0,-179.99)
        val points=route.finish().points;assertEquals(0f,points.first().x,.001f);assertEquals(.5f,points[1].x,.001f);assertEquals(1f,points.last().x,.001f)
        val still=RouteReducer(1,1000,10000,emptyList(),20);still.add(1000,40.0,-88.0);val p=still.finish().points.single();assertEquals(.5f,p.x,0f);assertEquals(.5f,p.y,0f)
        assertTrue(RouteReducer(0,1000,10000,emptyList(),20).finish().points.isEmpty())
    }
    @Test fun outOfOrderAndMissingRowsDoNotInventConnections(){
        val route=RouteReducer(5,1000,10000,emptyList(),20)
        route.add(1000,40.0,-88.0);route.add(3000,40.01,-88.0);route.add(2000,40.02,-88.0);route.missing(1);route.add(4000,40.03,-88.0)
        val r=route.finish();assertTrue(r.points.last().breakBefore);assertTrue(r.notice.isNotBlank())
    }
}
