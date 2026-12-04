const path = require('node:path');

function selectExecutableJar(candidates) {
  const jars = candidates.filter(candidate => candidate.endsWith('.jar') && !/-plain\.jar$/i.test(candidate));
  if (jars.length !== 1) {
    throw new Error(`Expected exactly one executable Spring Boot JAR, found ${jars.length}`);
  }
  return jars[0].replace(/\\/g, '/').split(path.sep).join('/');
}

module.exports = { selectExecutableJar };
