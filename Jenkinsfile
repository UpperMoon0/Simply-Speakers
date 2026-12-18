@Library('nstut-ci') _
def matrix
pipeline {
    agent none
    options {
        timestamps()
        skipDefaultCheckout(true)
        disableConcurrentBuilds(abortPrevious: true)
        timeout(time: 48, unit: 'HOURS')
        buildDiscarder(logRotator(numToKeepStr: '30', artifactNumToKeepStr: '15'))
    }
    stages {
        stage('prepare') {
            agent { label 'ci-role-general && ci-os-linux && ci-linux-container && ci-elastic-native-gradle' }
            steps {
                script {
                    deleteDir()
                    if (env.BRANCH_NAME != 'main' || env.CHANGE_ID ||
                        env.JOB_NAME != 'UpperMoon0-main/Simply-Speakers/main') {
                        error('Only host-managed canonical main is permitted')
                    }
                    String revision = '97f28bbcded8c85c0ac991c6441d70815f33c186'
                    dir('control') {
                        checkout([$class: 'GitSCM', branches: [[name: revision]],
                            userRemoteConfigs: [[url: 'ssh://git@ssh.github.com:443/UpperMoon0/NsTut-CICD.git',
                                                credentialsId: 'readonly-central-ci-library']]])
                        withEnv(['SPEAKERS_CONTROL=' + revision]) {
                            sh 'test "$(git rev-parse HEAD)" = "$SPEAKERS_CONTROL" && git merge-base --is-ancestor HEAD refs/remotes/origin/main'
                        }
                    }
                    matrix = load 'control/jenkins/migration/simply-speakers/matrix.groovy'
                    matrix.prepare()
                }
            }
        }
        stage('Independent native work') {
            steps { script { matrix.nativeChecks(null) } }
        }
        stage('Exact source gate and release bundle') {
            steps { script { matrix.aggregate(null) } }
        }
    }
}
