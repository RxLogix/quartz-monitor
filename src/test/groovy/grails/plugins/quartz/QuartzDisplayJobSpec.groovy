package grails.plugins.quartz

import org.quartz.JobExecutionContext
import org.quartz.JobExecutionException
import spock.lang.Specification

class QuartzDisplayJobSpec extends Specification {

    void "execute records timing and a complete status on success"() {
        given:
        Map<String, Object> jobDetails = [:]
        GrailsJobFactory.GrailsJob grailsJob = Mock()
        JobExecutionContext context = Mock()
        // sessionFactory/pluginManager null -> the Hibernate flush path is skipped
        QuartzDisplayJob displayJob = new QuartzDisplayJob(grailsJob, jobDetails, null, null)

        when:
        displayJob.execute(context)

        then:
        1 * grailsJob.getJob() >> new Object()
        1 * grailsJob.execute(context)

        and:
        jobDetails.status == 'complete'
        jobDetails.lastRun instanceof Date
        jobDetails.duration instanceof Long
        !jobDetails.error
    }

    void "execute records an error status and rethrows the failure wrapped as JobExecutionException"() {
        given:
        Map<String, Object> jobDetails = [:]
        GrailsJobFactory.GrailsJob grailsJob = Mock()
        JobExecutionContext context = Mock()
        QuartzDisplayJob displayJob = new QuartzDisplayJob(grailsJob, jobDetails, null, null)

        when:
        displayJob.execute(context)

        then:
        1 * grailsJob.getJob() >> new Object()
        1 * grailsJob.execute(context) >> { throw new IllegalStateException('boom') }

        and:
        JobExecutionException e = thrown()
        e.cause instanceof IllegalStateException
        jobDetails.status == 'error'
        jobDetails.error == 'IllegalStateException : boom'
        jobDetails.duration instanceof Long
    }

    void "execute rethrows an existing JobExecutionException without wrapping it"() {
        given:
        Map<String, Object> jobDetails = [:]
        GrailsJobFactory.GrailsJob grailsJob = Mock()
        JobExecutionContext context = Mock()
        JobExecutionException original = new JobExecutionException('already wrapped')
        QuartzDisplayJob displayJob = new QuartzDisplayJob(grailsJob, jobDetails, null, null)

        when:
        displayJob.execute(context)

        then:
        1 * grailsJob.getJob() >> new Object()
        1 * grailsJob.execute(context) >> { throw original }

        and:
        JobExecutionException e = thrown()
        e.is(original)
        jobDetails.status == 'error'
    }
}
