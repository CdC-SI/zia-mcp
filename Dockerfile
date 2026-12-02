FROM docker-commons.zas.admin.ch/zas/imagebase/application/java:25-openjdk-headless-ubi-2.9.1
COPY target/zia-mcp.jar /app/
CMD java \
    -XX:+UseG1GC \
    -XX:+ExplicitGCInvokesConcurrent \
    -XX:MaxGCPauseMillis=500 \
    -XX:ParallelGCThreads=2 \
    -Xms128M \
    -Xmx1024M \
    -XX:MinHeapFreeRatio=10 \
    -XX:MaxHeapFreeRatio=20 \
    -XX:GCTimeRatio=4 \
    -XX:AdaptiveSizePolicyWeight=90 \
    -jar /app/zia-mcp.jar
