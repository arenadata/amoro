<!--
 - Licensed to the Apache Software Foundation (ASF) under one
 - or more contributor license agreements.  See the NOTICE file
 - distributed with this work for additional information
 - regarding copyright ownership.  The ASF licenses this file
 - to you under the Apache License, Version 2.0 (the
 - "License"); you may not use this file except in compliance
 - with the License.  You may obtain a copy of the License at
 - 
 -     http://www.apache.org/licenses/LICENSE-2.0
 - 
 - Unless required by applicable law or agreed to in writing, software
 - distributed under the License is distributed on an "AS IS" BASIS,
 - WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 - See the License for the specific language governing permissions and 
 - limitations under the License.
-->

## Thrift API

### Install Thrift

To build and install the thrift compiler, run:

```
wget -nv https://archive.apache.org/dist/thrift/0.25.0/thrift-0.25.0.tar.gz
tar xzf thrift-0.25.0.tar.gz
cd thrift-0.25.0
chmod +x ./configure
./configure --disable-libs
sudo make install -j
```

Before regenerating the Java sources, check that `thrift --version` reports
`Thrift version 0.25.0`. The compiler must match the runtime in
`amoro-shade-thrift`.

### Compile Thrift

```shell
./mvnw -pl amoro-common -Pthrift-gen generate-sources
```
