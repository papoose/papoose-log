Papoose OSGi Log Service
=====
<em>An OSGi Log Service implementation.</em>

[![Build](https://github.com/papoose/papoose-log/actions/workflows/build.yml/badge.svg)](https://github.com/papoose/papoose-log/actions/workflows/build.yml)
[![Coverage Status](https://coveralls.io/repos/github/papoose/papoose-log/badge.svg?branch=master)](https://coveralls.io/github/papoose/papoose-log?branch=master)
[![TCK](https://img.shields.io/endpoint?url=https://papoose.github.io/papoose-tck/papoose-log/tck.json)](https://github.com/papoose/papoose-tck/blob/gh-pages/papoose-log/STATUS.md)
[![TCK + tests coverage](https://img.shields.io/endpoint?url=https://papoose.github.io/papoose-tck/papoose-log/coverage.json)](https://github.com/papoose/papoose-tck/blob/gh-pages/papoose-log/STATUS.md)

The Log Service provides a general purpose message logger for the OSGi Service
Platform. It consists of two services, one for logging information and
another for retrieving current or previously recorded log information.

Bundles can use the Log Service to log information for the Operator. Other
bundles, oriented toward management of the environment, can use the Log
Reader Service to retrieve Log Entry objects that were recorded recently or to
receive Log Entry objects as they are logged by other bundles.

### More Resources ###

*  Discuss Papoose at [https://groups.google.com/g/papoose-r4](https://groups.google.com/g/papoose-r4)
*  Learn even more at [https://www.papoose-r4.org](https://www.papoose-r4.org)
*  Check out code at [https://github.com/papoose/papoose-log](https://github.com/papoose/papoose-log)
